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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.pcm.headless.shared.data.results.MeasuringPointType;
import org.pcm.headless.shared.data.results.PlainMeasuringPoint;

import cipm.consistency.bridge.monitoring.records.PCMContextRecord;
import cipm.consistency.bridge.monitoring.records.ResourceUtilizationRecord;
import cipm.consistency.bridge.monitoring.records.ServiceCallRecord;
import cipm.consistency.cpr.measurementshelper.validation.InMemoryMonitoringDataSource;
import cipm.consistency.cpr.measurementshelper.validation.MonitoringDataSelector;
import cipm.consistency.cpr.measurementshelper.validation.ResourceDemandComparison;
import cipm.consistency.cpr.measurementshelper.validation.ResourceDemandComparison.Verdict;
import cipm.consistency.runtime.pipeline.validation.data.ValidationData;
import cipm.consistency.runtime.pipeline.validation.data.ValidationPoint;
import cipm.consistency.runtime.pipeline.validation.data.metric.ValidationMetricType;
import cipm.consistency.runtime.pipeline.validation.data.metric.value.DoubleMetricValue;

/**
 * Tests the acceptance criterion ({@link ResourceDemandComparison}) and the selection of the monitoring
 * data up to the validation time point ({@link MonitoringDataSelector}).
 *
 * @author Manar Mazkatli
 */
public class ResourceDemandComparisonTest {

    private final ResourceDemandComparison comparison = new ResourceDemandComparison();

    @Test
    public void candidateBetterInBothMetrics() {
        assertEquals(Verdict.CANDIDATE_BETTER,
                comparison.compare(data(point("p", 0.8, 30)), data(point("p", 0.2, 5)), null).getVerdict());
    }

    @Test
    public void candidateBetterInOneMetricAndEqualInTheOther() {
        assertEquals(Verdict.CANDIDATE_BETTER,
                comparison.compare(data(point("p", 0.5, 30)), data(point("p", 0.5, 5)), null).getVerdict());
    }

    @Test
    public void candidateWorseInOneMetricIsRejected() {
        // KS improves, WS degrades: not a closer match in all respects
        assertEquals(Verdict.CANDIDATE_WORSE,
                comparison.compare(data(point("p", 0.8, 5)), data(point("p", 0.2, 30)), null).getVerdict());
    }

    @Test
    public void equalMetricsAreEquivalent() {
        assertEquals(Verdict.EQUIVALENT,
                comparison.compare(data(point("p", 0.4, 12)), data(point("p", 0.4, 12)), null).getVerdict());
    }

    @Test
    public void differencesWithinRelativeToleranceAreEquivalent() {
        ResourceDemandComparison tolerant = new ResourceDemandComparison(ResourceDemandComparison.DEFAULT_METRICS,
                0.05, 0.0);
        assertEquals(Verdict.EQUIVALENT,
                tolerant.compare(data(point("p", 0.40, 12.0)), data(point("p", 0.39, 11.8)), null).getVerdict());
        assertEquals(Verdict.CANDIDATE_BETTER,
                tolerant.compare(data(point("p", 0.40, 12.0)), data(point("p", 0.30, 9.0)), null).getVerdict());
    }

    @Test
    public void meanOverAllCommonPointsIsCompared() {
        ResourceDemandComparison.Outcome outcome = comparison.compare(
                data(point("a", 0.2, 10), point("b", 0.8, 50), point("onlyBaseline", 0.0, 0)),
                data(point("a", 0.3, 12), point("b", 0.4, 20), point("onlyCandidate", 1.0, 99)), null);
        assertEquals(Verdict.CANDIDATE_BETTER, outcome.getVerdict());
        assertEquals(2, outcome.getPoints().size());
        ResourceDemandComparison.MetricSummary ks = outcome.getMetricSummaries().get(0);
        assertEquals(ValidationMetricType.KS_TEST, ks.getMetric());
        assertEquals(0.5, ks.getBaselineMean(), 1e-12);
        assertEquals(0.35, ks.getCandidateMean(), 1e-12);
        assertEquals(0.15, ks.getMeanImprovement(), 1e-12);
    }

    @Test
    public void insufficientDataWithoutComparablePoints() {
        // point without WS in the candidate
        ValidationPoint incomplete = point("p", 0.2, 5);
        incomplete.getMetricValues().removeIf(v -> v.type() == ValidationMetricType.WASSERSTEIN);
        assertEquals(Verdict.INSUFFICIENT_DATA,
                comparison.compare(data(point("p", 0.8, 30)), data(incomplete), null).getVerdict());
        assertEquals(Verdict.INSUFFICIENT_DATA,
                comparison.compare(data(point("p", 0.8, 30)), new ValidationData(), null).getVerdict());
        assertEquals(Verdict.INSUFFICIENT_DATA, comparison
            .compare(data(point("p", 0.8, 30)), data(point("p", 0.2, 5)), p -> false)
            .getVerdict());
    }

    @Test
    public void selectsOnlyCompletelyObservedRecords() {
        long t = 10_000L;
        PCMContextRecord finished = call(1_000, 9_000);
        PCMContextRecord endsAtT = call(5_000, t);
        PCMContextRecord running = call(9_000, 11_000);
        PCMContextRecord future = call(11_000, 12_000);
        PCMContextRecord utilPast = new ResourceUtilizationRecord("host", "host", "cpu", 0.5, 9_500);
        PCMContextRecord utilFuture = new ResourceUtilizationRecord("host", "host", "cpu", 0.9, 10_001);
        List<PCMContextRecord> all = new ArrayList<>(
                List.of(finished, running, utilPast, future, endsAtT, utilFuture));

        List<PCMContextRecord> selected = MonitoringDataSelector.selectUpTo(all, t);

        assertEquals(List.of(finished, utilPast, endsAtT), selected);
        assertEquals(2, MonitoringDataSelector.countServiceCalls(selected));
        assertEquals(selected, new InMemoryMonitoringDataSource(all).getRecordsUpTo(t));
        assertTrue(MonitoringDataSelector.selectUpTo(all, 0).isEmpty());
        assertFalse(MonitoringDataSelector.selectUpTo(null, t).iterator().hasNext());
    }

    // ------------------------------------------------------------------

    private static ServiceCallRecord call(long entry, long exit) {
        return new ServiceCallRecord("s", "e" + entry, "host", "host", "service", "", "", "", "", entry, exit);
    }

    private static ValidationData data(ValidationPoint... points) {
        ValidationData data = new ValidationData();
        data.setValidationPoints(List.of(points));
        return data;
    }

    /** A service-level validation point with metric values as produced by the existing metrics. */
    private static ValidationPoint point(String id, double ks, double ws) {
        ValidationPoint point = new ValidationPoint();
        point.setId(id);
        PlainMeasuringPoint measuringPoint = new PlainMeasuringPoint();
        measuringPoint.setType(MeasuringPointType.ENTRY_LEVEL_CALL);
        measuringPoint.setStringRepresentation(id);
        point.setMeasuringPoint(measuringPoint);
        // same construction as ServiceCallKSTestMetric / ServiceCallWassersteinDistanceMetric
        point.getMetricValues().add(new DoubleMetricValue(ks, ValidationMetricType.KS_TEST, false));
        point.getMetricValues().add(new DoubleMetricValue(ws, ValidationMetricType.WASSERSTEIN, false));
        return point;
    }
}
