/*******************************************************************************
 * Copyright (c) 2026
 * Karlsruhe Institute of Technology (KIT)
 *
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0
 * which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 *
 * Contributors:
 *     Manar Mazkatli - initial API and implementation
 ******************************************************************************/
package cipm.consistency.cpr.measurementshelper.validation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.palladiosimulator.pcm.seff.InternalAction;

import cipm.consistency.base.shared.pcm.InMemoryPCM;
import cipm.consistency.bridge.monitoring.records.PCMContextRecord;
import cipm.consistency.cpr.measurementshelper.ValidationHelper;
import cipm.consistency.cpr.measurementshelper.validation.ResourceDemandValidationResult.Decision;
import cipm.consistency.runtime.pipeline.validation.data.ValidationData;
import cipm.consistency.runtime.pipeline.validation.data.ValidationPoint;

/**
 * Comparative self-validation of resource demand updates.
 *
 * <p>For a candidate resource demand of an internal action, this validator
 * <ol>
 *   <li>selects the monitoring data observed up to the validation time point (one snapshot that is used
 *       for both simulations),</li>
 *   <li>creates two independent deep copies of the PCM, one with the currently accepted (old) and one with
 *       the candidate resource demand,</li>
 *   <li>simulates both copies with the same self-validation component (same workload, deployment and
 *       simulation settings) and computes the existing validation metrics,</li>
 *   <li>compares KS and WS of both simulations ({@link ResourceDemandComparison}) and</li>
 *   <li>accepts the candidate only if it is closer to the monitoring data.</li>
 * </ol>
 * The PCM passed in is never modified. Every failure (incomplete PCM, missing data, failed simulation)
 * results in a rejection, so the accepted value is kept.</p>
 *
 * <p>Simulation results are not reused between validations: other Reactions may change the PCM between
 * two validations (other internal actions, loops, ...), and the monitoring data grows with every
 * validation time point, so a cached baseline could silently compare against a different model. Identical
 * specifications are rejected without simulation.</p>
 *
 * @author Manar Mazkatli
 */
public class ResourceDemandValidator {

    private static final Logger LOGGER = Logger.getLogger(ResourceDemandValidator.class.getName());

    /** Default minimal number of service call records (the metrics need at least two values). */
    public static final int DEFAULT_MIN_SERVICE_CALL_RECORDS = 2;

    /** Default maximal number of history entries kept in memory. */
    public static final int DEFAULT_MAX_HISTORY_SIZE = 100_000;

    private final ValidationHelper validationHelper;
    private final IValidationMonitoringDataSource monitoringDataSource;
    private final ResourceDemandComparison comparison;
    private final Predicate<ValidationPoint> pointFilter;
    private final int minServiceCallRecords;
    private final int maxHistorySize;

    private final List<ResourceDemandValidationHistoryEntry> history = new ArrayList<>();
    private ResourceDemandValidationResult lastResult;
    private long sequence;

    /**
     * Creates a validator comparing KS and WS of all service-level validation points.
     *
     * @param validationHelper runs the simulations and computes the metrics
     * @param monitoringDataSource provides the monitoring data up to a validation time point
     */
    public ResourceDemandValidator(ValidationHelper validationHelper,
            IValidationMonitoringDataSource monitoringDataSource) {
        this(validationHelper, monitoringDataSource, new ResourceDemandComparison(), null,
                DEFAULT_MIN_SERVICE_CALL_RECORDS, DEFAULT_MAX_HISTORY_SIZE);
    }

    /**
     * @param validationHelper runs the simulations and computes the metrics
     * @param monitoringDataSource provides the monitoring data up to a validation time point
     * @param comparison the acceptance criterion
     * @param pointFilter restricts the compared validation points ({@code null} = all)
     * @param minServiceCallRecords minimal number of service call records required for a validation
     * @param maxHistorySize maximal number of kept history entries (oldest are dropped)
     */
    public ResourceDemandValidator(ValidationHelper validationHelper,
            IValidationMonitoringDataSource monitoringDataSource, ResourceDemandComparison comparison,
            Predicate<ValidationPoint> pointFilter, int minServiceCallRecords, int maxHistorySize) {
        this.validationHelper = Objects.requireNonNull(validationHelper, "validationHelper");
        this.monitoringDataSource = monitoringDataSource;
        this.comparison = Objects.requireNonNull(comparison, "comparison");
        this.pointFilter = pointFilter;
        this.minServiceCallRecords = Math.max(0, minServiceCallRecords);
        this.maxHistorySize = Math.max(1, maxHistorySize);
    }

    /**
     * Validates a candidate resource demand.
     *
     * @param actualPcm the actual PCM (only read and copied, never modified); may be {@code null}
     * @param internalActionId ID of the internal action whose resource demand is updated
     * @param oldSpecification the currently accepted resource demand specification
     * @param candidateSpecification the newly estimated resource demand specification
     * @param validationTimeNs the validation time point (Kieker record time in ns)
     * @return the result; only {@link Decision#ACCEPTED} allows to update the PCM
     */
    public synchronized ResourceDemandValidationResult validate(InMemoryPCM actualPcm, String internalActionId,
            String oldSpecification, String candidateSpecification, long validationTimeNs) {
        long start = System.currentTimeMillis();
        ResourceDemandValidationResult result = new ResourceDemandValidationResult(++sequence, internalActionId,
                validationTimeNs, oldSpecification, candidateSpecification);
        try {
            run(result, actualPcm, internalActionId, oldSpecification, candidateSpecification, validationTimeNs);
        } catch (RuntimeException e) {
            LOGGER.log(Level.WARNING, "Resource demand validation failed unexpectedly", e);
            result.decide(Decision.REJECTED_SIMULATION_FAILED, "Unexpected error: " + e);
        }
        result.setDurationMs(System.currentTimeMillis() - start);
        record(result);
        LOGGER.info(result.toString());
        return result;
    }

    private void run(ResourceDemandValidationResult result, InMemoryPCM actualPcm, String internalActionId,
            String oldSpecification, String candidateSpecification, long validationTimeNs) {
        // Step 0: preconditions
        if (candidateSpecification == null || oldSpecification == null || internalActionId == null) {
            result.decide(Decision.REJECTED_VALIDATION_UNAVAILABLE, "Missing action ID or specification");
            return;
        }
        if (oldSpecification.equals(candidateSpecification)) {
            result.decide(Decision.REJECTED_EQUIVALENT, "Candidate equals the accepted specification");
            return;
        }
        if (!isComplete(actualPcm)) {
            result.decide(Decision.REJECTED_VALIDATION_UNAVAILABLE,
                    "PCM incomplete (repository, system, allocation, resource environment or usage model missing)");
            return;
        }
        if (monitoringDataSource == null) {
            result.decide(Decision.REJECTED_VALIDATION_UNAVAILABLE, "No monitoring data source configured");
            return;
        }

        // Step 1: one snapshot of the monitoring data up to the validation time point, used for both runs.
        // It is filtered again so that a data source can never introduce future records.
        List<PCMContextRecord> monitoring = MonitoringDataSelector
            .selectUpTo(monitoringDataSource.getRecordsUpTo(validationTimeNs), validationTimeNs);
        result.setMonitoringData(monitoring);
        long serviceCalls = MonitoringDataSelector.countServiceCalls(monitoring);
        if (serviceCalls < minServiceCallRecords) {
            result.decide(Decision.REJECTED_INSUFFICIENT_DATA, "Only " + serviceCalls
                    + " service call record(s) up to the validation time point (required: " + minServiceCallRecords
                    + ")");
            return;
        }

        // Steps 2+3: independent copies with the old and the candidate resource demand
        InMemoryPCM baselinePcm = actualPcm.copyDeep();
        InMemoryPCM candidatePcm = actualPcm.copyDeep();
        InternalAction baselineAction = ResourceDemandAccess.findInternalAction(baselinePcm.getRepository(),
                internalActionId);
        InternalAction candidateAction = ResourceDemandAccess.findInternalAction(candidatePcm.getRepository(),
                internalActionId);
        if (baselineAction == null || candidateAction == null
                || !ResourceDemandAccess.setSpecification(baselineAction, oldSpecification)
                || !ResourceDemandAccess.setSpecification(candidateAction, candidateSpecification)) {
            result.decide(Decision.REJECTED_VALIDATION_UNAVAILABLE,
                    "Internal action or its resource demand not found in the PCM copy");
            return;
        }

        // Step 3: simulate with the old resource demand
        String taskPrefix = "rd-validation-" + result.getSequenceNumber();
        Optional<ValidationData> baseline = validationHelper.validate(baselinePcm, monitoring,
                taskPrefix + "-baseline");
        if (baseline.isEmpty()) {
            result.decide(Decision.REJECTED_SIMULATION_FAILED, "Baseline simulation failed");
            return;
        }
        result.setBaselineData(baseline.get());

        // Step 4: simulate with the candidate resource demand (same component, settings and data)
        Optional<ValidationData> candidate = validationHelper.validate(candidatePcm, monitoring,
                taskPrefix + "-candidate");
        if (candidate.isEmpty()) {
            result.decide(Decision.REJECTED_SIMULATION_FAILED, "Candidate simulation failed");
            return;
        }
        result.setCandidateData(candidate.get());

        // Step 5+6: compare and decide
        ResourceDemandComparison.Outcome outcome = comparison.compare(baseline.get(), candidate.get(), pointFilter);
        result.setComparison(outcome);
        String summary = outcome.getMetricSummaries().toString();
        switch (outcome.getVerdict()) {
        case CANDIDATE_BETTER:
            result.decide(Decision.ACCEPTED, "Candidate closer to monitoring data: " + summary);
            break;
        case CANDIDATE_WORSE:
            result.decide(Decision.REJECTED_NOT_BETTER, "Candidate not better in all metrics: " + summary);
            break;
        case EQUIVALENT:
            result.decide(Decision.REJECTED_EQUIVALENT, "No metric improved: " + summary);
            break;
        case INSUFFICIENT_DATA:
        default:
            result.decide(Decision.REJECTED_INSUFFICIENT_DATA,
                    "No validation point with " + comparison.getMetrics() + " in both simulations");
            break;
        }
    }

    private static boolean isComplete(InMemoryPCM pcm) {
        return pcm != null && pcm.getRepository() != null && pcm.getSystem() != null
                && pcm.getAllocationModel() != null && pcm.getResourceEnvironmentModel() != null
                && pcm.getUsageModel() != null;
    }

    private void record(ResourceDemandValidationResult result) {
        lastResult = result;
        history.add(result.toHistoryEntry());
        while (history.size() > maxHistorySize) {
            history.remove(0);
        }
    }

    /** @return the complete result of the most recent validation, or {@code null} */
    public synchronized ResourceDemandValidationResult getLastResult() {
        return lastResult;
    }

    /** @return compact entries of all validations (oldest first) */
    public synchronized List<ResourceDemandValidationHistoryEntry> getHistory() {
        return Collections.unmodifiableList(new ArrayList<>(history));
    }

    /** Removes all history entries and the last result (e.g. between independent experiments). */
    public synchronized void clearHistory() {
        history.clear();
        lastResult = null;
    }
}
