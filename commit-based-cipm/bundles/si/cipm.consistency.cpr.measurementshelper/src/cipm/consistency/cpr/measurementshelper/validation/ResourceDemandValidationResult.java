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

import java.util.List;

import cipm.consistency.bridge.monitoring.records.PCMContextRecord;
import cipm.consistency.runtime.pipeline.validation.data.ValidationData;

/**
 * Complete result of one comparative self-validation of a resource demand update.
 *
 * <p>Holds the intermediate data (monitoring data, baseline and candidate validation results,
 * per-point metric comparison) for later inspection. Only the most recent result is kept by the
 * {@link ResourceDemandValidator}; a compact {@link ResourceDemandValidationHistoryEntry} of every run
 * is kept in its history.</p>
 *
 * @author Manar Mazkatli
 */
public class ResourceDemandValidationResult {

    /** Final decision of a validation. Only {@link #ACCEPTED} allows to update the PCM. */
    public enum Decision {
        /** The candidate produces more accurate simulation results and is accepted. */
        ACCEPTED,
        /** The candidate produces less accurate results in at least one metric. */
        REJECTED_NOT_BETTER,
        /** The candidate is not more accurate than the accepted value (no metric improves). */
        REJECTED_EQUIVALENT,
        /** A simulation failed or produced no validation points. */
        REJECTED_SIMULATION_FAILED,
        /** Not enough monitoring data (up to the validation time point) or no comparable validation point. */
        REJECTED_INSUFFICIENT_DATA,
        /** The validation could not be executed (incomplete PCM, missing internal action, no data source). */
        REJECTED_VALIDATION_UNAVAILABLE;

        /** @return {@code true} only for {@link #ACCEPTED} */
        public boolean isAccepted() {
            return this == ACCEPTED;
        }
    }

    private final long sequenceNumber;
    private final String internalActionId;
    private final long validationTimeNs;
    private final String oldSpecification;
    private final String candidateSpecification;

    private Decision decision;
    private String reason;
    private List<PCMContextRecord> monitoringData = List.of();
    private ValidationData baselineData;
    private ValidationData candidateData;
    private ResourceDemandComparison.Outcome comparison;
    private long durationMs;

    /**
     * Creates an undecided result; the validator sets the decision and the intermediate data.
     *
     * @param sequenceNumber running number of the validation
     * @param internalActionId ID of the validated internal action
     * @param validationTimeNs validation time point (Kieker time in ns)
     * @param oldSpecification currently accepted resource demand specification
     * @param candidateSpecification newly estimated resource demand specification
     */
    public ResourceDemandValidationResult(long sequenceNumber, String internalActionId, long validationTimeNs,
            String oldSpecification, String candidateSpecification) {
        this.sequenceNumber = sequenceNumber;
        this.internalActionId = internalActionId;
        this.validationTimeNs = validationTimeNs;
        this.oldSpecification = oldSpecification;
        this.candidateSpecification = candidateSpecification;
    }

    ResourceDemandValidationResult decide(Decision decision, String reason) {
        this.decision = decision;
        this.reason = reason;
        return this;
    }

    void setMonitoringData(List<PCMContextRecord> monitoringData) {
        this.monitoringData = monitoringData == null ? List.of() : monitoringData;
    }

    void setBaselineData(ValidationData baselineData) {
        this.baselineData = baselineData;
    }

    void setCandidateData(ValidationData candidateData) {
        this.candidateData = candidateData;
    }

    void setComparison(ResourceDemandComparison.Outcome comparison) {
        this.comparison = comparison;
    }

    void setDurationMs(long durationMs) {
        this.durationMs = durationMs;
    }

    /** @return whether the candidate was accepted and may be written into the actual PCM */
    public boolean isAccepted() {
        return decision != null && decision.isAccepted();
    }

    public long getSequenceNumber() {
        return sequenceNumber;
    }

    public String getInternalActionId() {
        return internalActionId;
    }

    public long getValidationTimeNs() {
        return validationTimeNs;
    }

    public String getOldSpecification() {
        return oldSpecification;
    }

    public String getCandidateSpecification() {
        return candidateSpecification;
    }

    /** @return the specification that is accepted after this validation */
    public String getAcceptedSpecification() {
        return isAccepted() ? candidateSpecification : oldSpecification;
    }

    public Decision getDecision() {
        return decision;
    }

    public String getReason() {
        return reason;
    }

    /** @return the (identical) monitoring data both simulations were validated against */
    public List<PCMContextRecord> getMonitoringData() {
        return monitoringData;
    }

    /** @return validation results of the simulation with the old resource demand, or {@code null} */
    public ValidationData getBaselineData() {
        return baselineData;
    }

    /** @return validation results of the simulation with the candidate resource demand, or {@code null} */
    public ValidationData getCandidateData() {
        return candidateData;
    }

    /** @return the metric comparison, or {@code null} if the simulations were not compared */
    public ResourceDemandComparison.Outcome getComparison() {
        return comparison;
    }

    public long getDurationMs() {
        return durationMs;
    }

    /** @return a compact representation for the validation history */
    public ResourceDemandValidationHistoryEntry toHistoryEntry() {
        return new ResourceDemandValidationHistoryEntry(this);
    }

    @Override
    public String toString() {
        return String.format("ResourceDemandValidation#%d[action=%s, t=%d, old=%s, candidate=%s, decision=%s, reason=%s]",
                sequenceNumber, internalActionId, validationTimeNs, oldSpecification, candidateSpecification,
                decision, reason);
    }
}
