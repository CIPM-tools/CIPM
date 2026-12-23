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
package cipm.consistency.vsum.test.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.emf.ecore.util.EcoreUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.palladiosimulator.pcm.allocation.Allocation;
import org.palladiosimulator.pcm.allocation.AllocationFactory;
import org.palladiosimulator.pcm.core.CoreFactory;
import org.palladiosimulator.pcm.core.PCMRandomVariable;
import org.palladiosimulator.pcm.repository.BasicComponent;
import org.palladiosimulator.pcm.repository.Repository;
import org.palladiosimulator.pcm.repository.RepositoryFactory;
import org.palladiosimulator.pcm.resourceenvironment.ResourceenvironmentFactory;
import org.palladiosimulator.pcm.seff.InternalAction;
import org.palladiosimulator.pcm.seff.ResourceDemandingSEFF;
import org.palladiosimulator.pcm.seff.SeffFactory;
import org.palladiosimulator.pcm.seff.seff_performance.ParametricResourceDemand;
import org.palladiosimulator.pcm.seff.seff_performance.SeffPerformanceFactory;
import org.palladiosimulator.pcm.system.SystemFactory;
import org.palladiosimulator.pcm.usagemodel.UsageModel;
import org.palladiosimulator.pcm.usagemodel.UsagemodelFactory;
import org.pcm.headless.shared.data.results.MeasuringPointType;
import org.pcm.headless.shared.data.results.PlainMeasuringPoint;

import com.fasterxml.jackson.databind.json.JsonMapper;

import cipm.consistency.base.shared.pcm.InMemoryPCM;
import cipm.consistency.bridge.monitoring.records.PCMContextRecord;
import cipm.consistency.bridge.monitoring.records.ServiceCallRecord;
import cipm.consistency.cpr.measurementshelper.MeasurementsHelper;
import cipm.consistency.cpr.measurementshelper.ValidationHelper;
import cipm.consistency.cpr.measurementshelper.validation.InMemoryMonitoringDataSource;
import cipm.consistency.cpr.measurementshelper.validation.ResourceDemandAccess;
import cipm.consistency.cpr.measurementshelper.validation.ResourceDemandComparison;
import cipm.consistency.cpr.measurementshelper.validation.ResourceDemandValidationHistoryEntry;
import cipm.consistency.cpr.measurementshelper.validation.ResourceDemandValidationResult;
import cipm.consistency.cpr.measurementshelper.validation.ResourceDemandValidationResult.Decision;
import cipm.consistency.cpr.measurementshelper.validation.ResourceDemandValidator;
import cipm.consistency.measurements.InternalActionRecord;
import cipm.consistency.measurements.MeasurementsFactory;
import cipm.consistency.runtime.pipeline.validation.IValidationProcessor;
import cipm.consistency.runtime.pipeline.validation.data.TimeValueDistribution;
import cipm.consistency.runtime.pipeline.validation.data.ValidationData;
import cipm.consistency.runtime.pipeline.validation.data.ValidationMetricValue;
import cipm.consistency.runtime.pipeline.validation.data.ValidationPoint;
import cipm.consistency.runtime.pipeline.validation.data.metric.ValidationMetricType;
import cipm.consistency.runtime.pipeline.validation.data.metric.impl.ServiceCallKSTestMetric;
import cipm.consistency.runtime.pipeline.validation.data.metric.impl.ServiceCallWassersteinDistanceMetric;

/**
 * Tests the comparative self-validation of resource demand updates
 * ({@link ResourceDemandValidator}, {@link MeasurementsHelper#updateResourceDemand}).
 *
 * <p>The headless PCM simulation is replaced by {@link FakeSimulationProcessor}, which derives the
 * simulated response times of the service from the resource demand in the simulated PCM copy, builds the
 * monitored response times from the passed service call records like {@code MonitoringDataEnrichment}, and
 * computes KS and WS with the existing metric implementations, like {@code ValidationFeedbackComponent}.</p>
 *
 * @author Manar Mazkatli
 */
public class ResourceDemandValidatorTest {

    private static final String ACTION_ID = "_internalAction_1";
    private static final String SERVICE = "confirmOrder";
    private static final long MS = 1_000_000L;
    /** Validation time point (Kieker record time in ns). */
    private static final long T = 1_000_000L * MS;

    private Repository repository;
    private InternalAction actualAction;
    private InMemoryPCM actualPcm;
    private InMemoryMonitoringDataSource dataSource;
    private FakeSimulationProcessor processor;
    private ResourceDemandValidator validator;

    /** Builds an actual PCM with resource demand 100 ms and a validator using the fake simulation. */
    @BeforeEach
    public void setUp() {
        buildPcm("100");
        dataSource = new InMemoryMonitoringDataSource();
        processor = new FakeSimulationProcessor();
        validator = new ResourceDemandValidator(new ValidationHelper(processor), dataSource);
    }

    /** Removes the validator from the static {@link MeasurementsHelper} so that other tests are not affected. */
    @AfterEach
    public void tearDown() {
        MeasurementsHelper.resetToDefault();
    }

    // ------------------------------------------------------------------
    // Scenario 1-3: acceptance decision
    // ------------------------------------------------------------------

    @Test
    public void acceptsCandidateThatIsCloserToMonitoringData() {
        dataSource.addRecords(serviceCalls(50, T - 30_000 * MS, 20));

        ResourceDemandValidationResult result = validator.validate(actualPcm, ACTION_ID, "100", "50", T);

        assertEquals(Decision.ACCEPTED, result.getDecision(), result.getReason());
        assertEquals("50", result.getAcceptedSpecification());
        assertEquals(2, processor.calls.size());
        assertEquals("100", processor.calls.get(0).simulatedSpec, "baseline simulates the old value");
        assertEquals("50", processor.calls.get(1).simulatedSpec, "candidate simulates the new value");
        ResourceDemandComparison.MetricSummary ks = summary(result, ValidationMetricType.KS_TEST);
        ResourceDemandComparison.MetricSummary ws = summary(result, ValidationMetricType.WASSERSTEIN);
        assertTrue(ks.getCandidateMean() < ks.getBaselineMean());
        assertTrue(ws.getCandidateMean() < ws.getBaselineMean());
        // the validator never writes the actual PCM
        assertEquals("100", ResourceDemandAccess.getSpecification(actualAction));
    }

    @Test
    public void rejectsCandidateThatIsFartherFromMonitoringData() {
        buildPcm("50");
        dataSource.addRecords(serviceCalls(50, T - 30_000 * MS, 20));
        enableValidation();

        boolean updated = MeasurementsHelper.updateResourceDemand(record(T), actualAction, "100", actualPcm);

        assertFalse(updated);
        assertEquals(Decision.REJECTED_NOT_BETTER, validator.getLastResult().getDecision());
        assertEquals("50", ResourceDemandAccess.getSpecification(actualAction));
    }

    @Test
    public void rejectsCandidateWithEquivalentAccuracy() {
        buildPcm("50");
        dataSource.addRecords(serviceCalls(50, T - 30_000 * MS, 20));
        enableValidation();

        // different specification, identical simulated behavior
        boolean updated = MeasurementsHelper.updateResourceDemand(record(T), actualAction, "50.0", actualPcm);

        assertFalse(updated);
        ResourceDemandValidationResult result = validator.getLastResult();
        assertEquals(Decision.REJECTED_EQUIVALENT, result.getDecision(), result.getReason());
        assertEquals(2, processor.calls.size(), "equivalence is decided on the simulation results");
        assertEquals("50", ResourceDemandAccess.getSpecification(actualAction));
    }

    @Test
    public void rejectsIdenticalSpecificationWithoutSimulation() {
        dataSource.addRecords(serviceCalls(50, T - 30_000 * MS, 20));

        ResourceDemandValidationResult result = validator.validate(actualPcm, ACTION_ID, "100", "100", T);

        assertEquals(Decision.REJECTED_EQUIVALENT, result.getDecision());
        assertTrue(processor.calls.isEmpty());
    }

    // ------------------------------------------------------------------
    // Scenario 4-5: failures and missing data never overwrite the accepted value
    // ------------------------------------------------------------------

    @Test
    public void keepsOldValueIfCandidateSimulationFails() {
        dataSource.addRecords(serviceCalls(50, T - 30_000 * MS, 20));
        processor.failCandidate = true; // the real component returns empty ValidationData then
        enableValidation();

        boolean updated = MeasurementsHelper.updateResourceDemand(record(T), actualAction, "50", actualPcm);

        assertFalse(updated);
        assertEquals(Decision.REJECTED_SIMULATION_FAILED, validator.getLastResult().getDecision());
        assertEquals("100", ResourceDemandAccess.getSpecification(actualAction));
    }

    @Test
    public void keepsOldValueIfBaselineSimulationThrows() {
        dataSource.addRecords(serviceCalls(50, T - 30_000 * MS, 20));
        processor.throwOnBaseline = true;
        enableValidation();

        boolean updated = MeasurementsHelper.updateResourceDemand(record(T), actualAction, "50", actualPcm);

        assertFalse(updated);
        assertEquals(Decision.REJECTED_SIMULATION_FAILED, validator.getLastResult().getDecision());
        assertEquals(1, processor.calls.size(), "candidate is not simulated after a failed baseline");
        assertEquals(1, processor.clearCount, "simulation data is cleared after the failed run");
        assertEquals("100", ResourceDemandAccess.getSpecification(actualAction));
    }

    @Test
    public void keepsOldValueIfNoMonitoringDataIsAvailableUpToTheValidationTimePoint() {
        // only data observed after the validation time point
        dataSource.addRecords(serviceCalls(50, T + MS, 20));
        enableValidation();

        boolean updated = MeasurementsHelper.updateResourceDemand(record(T), actualAction, "50", actualPcm);

        assertFalse(updated);
        assertEquals(Decision.REJECTED_INSUFFICIENT_DATA, validator.getLastResult().getDecision());
        assertTrue(processor.calls.isEmpty(), "no simulation without validation data");
        assertEquals("100", ResourceDemandAccess.getSpecification(actualAction));
    }

    @Test
    public void keepsOldValueIfNoValidationPointHasComparableMetrics() {
        dataSource.addRecords(serviceCalls(50, T - 30_000 * MS, 20));
        processor.withoutMetrics = true;
        enableValidation();

        boolean updated = MeasurementsHelper.updateResourceDemand(record(T), actualAction, "50", actualPcm);

        assertFalse(updated);
        assertEquals(Decision.REJECTED_INSUFFICIENT_DATA, validator.getLastResult().getDecision());
        assertEquals("100", ResourceDemandAccess.getSpecification(actualAction));
    }

    @Test
    public void keepsOldValueIfPcmIsIncomplete() {
        dataSource.addRecords(serviceCalls(50, T - 30_000 * MS, 20));
        enableValidation();
        // e.g. the Allocation correspondence is missing in the VSUM
        InMemoryPCM incomplete = MeasurementsHelper.createValidationPcm(repository, null,
                UsagemodelFactory.eINSTANCE.createUsageModel());
        assertNull(incomplete);

        boolean updated = MeasurementsHelper.updateResourceDemand(record(T), actualAction, "50", incomplete);

        assertFalse(updated);
        assertEquals(Decision.REJECTED_VALIDATION_UNAVAILABLE, validator.getLastResult().getDecision());
        assertEquals("100", ResourceDemandAccess.getSpecification(actualAction));
    }

    @Test
    public void appliesCandidateWithoutValidatorEvenIfPcmIsIncomplete() {
        // validation disabled (default): previous behavior, missing models do not prevent the update
        assertFalse(MeasurementsHelper.isResourceDemandValidationEnabled());

        boolean updated = MeasurementsHelper.updateResourceDemand(record(T), actualAction, "50", null);

        assertTrue(updated);
        assertEquals("50", ResourceDemandAccess.getSpecification(actualAction));
    }

    // ------------------------------------------------------------------
    // Scenario 6-7: monitoring data selection
    // ------------------------------------------------------------------

    @Test
    public void bothSimulationsUseTheSameMonitoringData() {
        dataSource.addRecords(serviceCalls(50, T - 30_000 * MS, 20));

        ResourceDemandValidationResult result = validator.validate(actualPcm, ACTION_ID, "100", "50", T);

        assertEquals(2, processor.calls.size());
        List<PCMContextRecord> baselineData = processor.calls.get(0).monitoringData;
        List<PCMContextRecord> candidateData = processor.calls.get(1).monitoringData;
        assertSame(baselineData, candidateData);
        assertEquals(20, baselineData.size());
        assertSame(result.getMonitoringData(), baselineData);
    }

    @Test
    public void excludesMonitoringDataObservedAfterTheValidationTimePoint() {
        List<ServiceCallRecord> past = serviceCalls(50, T - 30_000 * MS, 20);
        // a call that started before but ended after the validation time point
        ServiceCallRecord running = serviceCall(T - 10 * MS, T + 10 * MS);
        // future calls with a very different response time
        List<ServiceCallRecord> future = serviceCalls(400, T + MS, 50);
        List<PCMContextRecord> all = new ArrayList<>(past);
        all.add(running);
        all.addAll(future);
        dataSource.addRecords(all);

        ResourceDemandValidationResult result = validator.validate(actualPcm, ACTION_ID, "100", "50", T);

        List<PCMContextRecord> used = processor.calls.get(0).monitoringData;
        assertEquals(past, used);
        assertFalse(used.contains(running));
        assertTrue(used.stream().allMatch(r -> ((ServiceCallRecord) r).getExitTime() <= T));
        ResourceDemandValidationHistoryEntry entry = validator.getHistory().get(0);
        assertEquals(20, entry.getMonitoringRecordCount());
        assertTrue(entry.getLatestMonitoringTimeNs() <= T);
        // the decision is based on the past data only (about 50 ms)
        assertEquals(Decision.ACCEPTED, result.getDecision(), result.getReason());
    }

    // ------------------------------------------------------------------
    // Scenario 8-9: the actual PCM
    // ------------------------------------------------------------------

    @Test
    public void actualPcmRemainsUnchangedDuringBothSimulations() {
        dataSource.addRecords(serviceCalls(50, T - 30_000 * MS, 20));
        Repository before = EcoreUtil.copy(repository);

        validator.validate(actualPcm, ACTION_ID, "100", "50", T);

        assertEquals(2, processor.calls.size());
        for (FakeSimulationProcessor.Call call : processor.calls) {
            assertNotSame(actualPcm, call.pcm);
            assertNotSame(repository, call.pcm.getRepository(), "simulations run on copies");
            assertNotSame(actualPcm.getAllocationModel(), call.pcm.getAllocationModel());
            assertNotSame(actualPcm.getUsageModel(), call.pcm.getUsageModel());
            assertEquals("100", call.actualSpecDuringSimulation);
        }
        assertNotSame(processor.calls.get(0).pcm.getRepository(), processor.calls.get(1).pcm.getRepository(),
                "baseline and candidate use independent copies");
        assertTrue(EcoreUtil.equals(before, repository), "actual repository unchanged");
    }

    @Test
    public void actualPcmIsUpdatedOnlyAfterTheCandidateWasAccepted() {
        dataSource.addRecords(serviceCalls(50, T - 30_000 * MS, 20));
        enableValidation();

        boolean updated = MeasurementsHelper.updateResourceDemand(record(T), actualAction, "50", actualPcm);

        assertTrue(updated);
        assertEquals(Decision.ACCEPTED, validator.getLastResult().getDecision());
        assertEquals(2, processor.calls.size());
        processor.calls.forEach(call -> assertEquals("100", call.actualSpecDuringSimulation));
        assertEquals("50", ResourceDemandAccess.getSpecification(actualAction));
        assertEquals(T, validator.getLastResult().getValidationTimeNs(), "record exit time is the time point");
    }

    // ------------------------------------------------------------------
    // Result storage
    // ------------------------------------------------------------------

    @Test
    public void keepsIntermediateResultsAndCompactHistory() throws Exception {
        dataSource.addRecords(serviceCalls(50, T - 30_000 * MS, 20));
        enableValidation();

        MeasurementsHelper.updateResourceDemand(record(T), actualAction, "50", actualPcm); // accepted
        MeasurementsHelper.updateResourceDemand(record(T + MS), actualAction, "100", actualPcm); // rejected

        ResourceDemandValidationResult last = validator.getLastResult();
        assertNotNull(last.getBaselineData());
        assertNotNull(last.getCandidateData());
        assertEquals(1, last.getComparison().getPoints().size());
        assertEquals("50", last.getOldSpecification());

        List<ResourceDemandValidationHistoryEntry> history = validator.getHistory();
        assertEquals(2, history.size());
        assertEquals(Decision.ACCEPTED, history.get(0).getDecision());
        assertEquals(Decision.REJECTED_NOT_BETTER, history.get(1).getDecision());
        assertEquals("50", history.get(1).getAcceptedSpecification());
        assertEquals(2, history.get(1).getMetricSummaries().size());

        String json = new JsonMapper().writeValueAsString(history);
        assertTrue(json.contains("REJECTED_NOT_BETTER"));
        assertTrue(json.contains("Wasserstein distance"));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private void enableValidation() {
        MeasurementsHelper.setResourceDemandValidator(validator);
    }

    private void buildPcm(String specification) {
        repository = RepositoryFactory.eINSTANCE.createRepository();
        BasicComponent component = RepositoryFactory.eINSTANCE.createBasicComponent();
        repository.getComponents__Repository().add(component);
        ResourceDemandingSEFF seff = SeffFactory.eINSTANCE.createResourceDemandingSEFF();
        component.getServiceEffectSpecifications__BasicComponent().add(seff);
        actualAction = SeffFactory.eINSTANCE.createInternalAction();
        actualAction.setId(ACTION_ID);
        seff.getSteps_Behaviour().add(actualAction);
        ParametricResourceDemand demand = SeffPerformanceFactory.eINSTANCE.createParametricResourceDemand();
        PCMRandomVariable variable = CoreFactory.eINSTANCE.createPCMRandomVariable();
        variable.setSpecification(specification);
        demand.setSpecification_ParametericResourceDemand(variable);
        actualAction.getResourceDemand_Action().add(demand);

        Allocation allocation = AllocationFactory.eINSTANCE.createAllocation();
        allocation.setSystem_Allocation(SystemFactory.eINSTANCE.createSystem());
        allocation.setTargetResourceEnvironment_Allocation(
                ResourceenvironmentFactory.eINSTANCE.createResourceEnvironment());
        UsageModel usageModel = UsagemodelFactory.eINSTANCE.createUsageModel();
        actualPcm = MeasurementsHelper.createValidationPcm(repository, allocation, usageModel);
        assertNotNull(actualPcm);
        if (processor != null) {
            processor.actualAction = actualAction;
        }
    }

    private static InternalActionRecord record(long exitTime) {
        InternalActionRecord record = MeasurementsFactory.eINSTANCE.createInternalActionRecord();
        record.setInternalActionID(ACTION_ID);
        record.setEntryTime(exitTime - 50 * MS);
        record.setExitTime(exitTime);
        return record;
    }

    /** Service calls with response times of about {@code responseTimeMs} (+-2 ms), one per second. */
    private static List<ServiceCallRecord> serviceCalls(int responseTimeMs, long firstEntryTime, int count) {
        List<ServiceCallRecord> records = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            long entry = firstEntryTime + i * 1000 * MS;
            long responseTime = (responseTimeMs + (i % 5) - 2) * MS;
            records.add(serviceCall(entry, entry + responseTime));
        }
        return records;
    }

    private static ServiceCallRecord serviceCall(long entry, long exit) {
        return new ServiceCallRecord("session", "exec-" + entry, "host", "host", SERVICE, "", "", "", "", entry,
                exit);
    }

    private static ResourceDemandComparison.MetricSummary summary(ResourceDemandValidationResult result,
            ValidationMetricType type) {
        return result.getComparison()
            .getMetricSummaries()
            .stream()
            .filter(s -> s.getMetric() == type)
            .findFirst()
            .orElseThrow();
    }

    /**
     * Replaces the headless simulation: the simulated response time of the service equals the resource
     * demand (in ms) of the internal action in the simulated PCM copy (+-2 ms).
     */
    private class FakeSimulationProcessor implements IValidationProcessor {

        private class Call {
            final InMemoryPCM pcm;
            final List<PCMContextRecord> monitoringData;
            final String simulatedSpec;
            final String actualSpecDuringSimulation;

            Call(InMemoryPCM pcm, List<PCMContextRecord> monitoringData, String simulatedSpec,
                    String actualSpecDuringSimulation) {
                this.pcm = pcm;
                this.monitoringData = monitoringData;
                this.simulatedSpec = simulatedSpec;
                this.actualSpecDuringSimulation = actualSpecDuringSimulation;
            }
        }

        final List<Call> calls = new ArrayList<>();
        InternalAction actualAction = ResourceDemandValidatorTest.this.actualAction;
        int clearCount;
        boolean failCandidate;
        boolean throwOnBaseline;
        boolean withoutMetrics;

        /**
         * Records the call and returns one validation point whose simulated response times follow the
         * resource demand of the simulated copy, compared against the passed monitoring data. The flags
         * simulate a failed candidate simulation, a crashing baseline simulation or missing metrics.
         */
        @Override
        public ValidationData process(InMemoryPCM instance, List<PCMContextRecord> monitoringData, String taskName) {
            InternalAction simulatedAction = ResourceDemandAccess.findInternalAction(instance.getRepository(),
                    ACTION_ID);
            String simulatedSpec = ResourceDemandAccess.getSpecification(simulatedAction);
            calls.add(new Call(instance, monitoringData, simulatedSpec,
                    ResourceDemandAccess.getSpecification(actualAction)));

            if (throwOnBaseline && taskName.endsWith("-baseline")) {
                throw new IllegalStateException("simulation crashed");
            }
            if (failCandidate && taskName.endsWith("-candidate")) {
                return new ValidationData();
            }

            ValidationPoint point = new ValidationPoint();
            PlainMeasuringPoint measuringPoint = new PlainMeasuringPoint();
            measuringPoint.setType(MeasuringPointType.ENTRY_LEVEL_CALL);
            measuringPoint.setStringRepresentation(SERVICE);
            measuringPoint.setSourceIds(List.of("entryCall", SERVICE));
            point.setMeasuringPoint(measuringPoint);
            point.setId("responseTime-entryCall-" + SERVICE);
            point.setServiceId(SERVICE);

            double demandMs = Double.parseDouble(simulatedSpec);
            TimeValueDistribution analysis = new TimeValueDistribution();
            for (int i = 0; i < 50; i++) {
                analysis.addValueX(i);
                analysis.addValueY(demandMs + (i % 5) - 2);
            }
            point.setAnalysisDistribution(analysis);

            TimeValueDistribution monitoring = new TimeValueDistribution();
            for (PCMContextRecord rec : monitoringData) {
                if (rec instanceof ServiceCallRecord) {
                    ServiceCallRecord call = (ServiceCallRecord) rec;
                    monitoring.addValueX(call.getEntryTime() / 1_000_000_000.0D);
                    monitoring.addValueY((call.getExitTime() - call.getEntryTime()) / 1_000_000.0D);
                }
            }
            point.setMonitoringDistribution(monitoring);

            if (!withoutMetrics) {
                for (ValidationMetricValue value : List.of(new ServiceCallKSTestMetric().calculate(point),
                        new ServiceCallWassersteinDistanceMetric().calculate(point))) {
                    if (value != null) {
                        point.getMetricValues().add(value);
                    }
                }
            }

            ValidationData data = new ValidationData();
            data.setValidationPoints(List.of(point));
            return data;
        }

        @Override
        public void clearSimulationData() {
            clearCount++;
        }
    }
}
