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
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import cipm.consistency.runtime.pipeline.validation.data.ValidationData;
import cipm.consistency.runtime.pipeline.validation.data.ValidationMetricValue;
import cipm.consistency.runtime.pipeline.validation.data.ValidationPoint;
import cipm.consistency.runtime.pipeline.validation.data.metric.ValidationMetricType;
import cipm.consistency.runtime.pipeline.validation.data.metric.value.DoubleMetricValue;

/**
 * Compares the validation results of a baseline simulation (old, accepted resource demand) with the
 * validation results of a candidate simulation (new, estimated resource demand).
 *
 * <p>The metric values are those computed by the existing metric implementations of the
 * self-validation ({@code ServiceCallKSTestMetric}, {@code ServiceCallWassersteinDistanceMetric}) in
 * {@code ValidationFeedbackComponent}. Both describe a distance between the simulated and the monitored
 * response time distribution of a validation point:
 * <ul>
 *   <li>KS: the two-sample Kolmogorov-Smirnov <em>statistic</em> D (maximum distance of the empirical
 *       CDFs), not a p-value.</li>
 *   <li>WS: the Wasserstein (earth mover's) distance.</li>
 * </ul>
 * Their ordering is taken from the metric values themselves via {@link ValidationMetricValue#compare}
 * (both are created with {@code orderedAscending = false}, i.e. lower is better), which is also the
 * semantics used by {@link ValidationData#calculateImprovmentScore}.</p>
 *
 * <p>Acceptance criterion (Pareto dominance with tolerance): only validation points that are present in
 * both results and carry all compared metrics in both results are considered. For every metric, the mean
 * improvement over these points is computed (positive = candidate closer to the monitoring data). The
 * candidate is better if it is not worse in any metric and strictly better in at least one metric. A
 * difference within the tolerance counts as equal. If no point is comparable, the result is
 * {@link Verdict#INSUFFICIENT_DATA}.</p>
 *
 * @author Manar Mazkatli
 */
public class ResourceDemandComparison {

    /** The overall verdict of a comparison. */
    public enum Verdict {
        /** The candidate is closer to the monitoring data. */
        CANDIDATE_BETTER,
        /** The candidate is farther from the monitoring data in at least one metric. */
        CANDIDATE_WORSE,
        /** No metric differs beyond the tolerance. */
        EQUIVALENT,
        /** No validation point could be compared. */
        INSUFFICIENT_DATA
    }

    /** The metrics compared by default. */
    public static final List<ValidationMetricType> DEFAULT_METRICS = List.of(ValidationMetricType.KS_TEST,
            ValidationMetricType.WASSERSTEIN);

    /** Default absolute tolerance, below which differences are treated as numerical noise. */
    public static final double DEFAULT_ABSOLUTE_TOLERANCE = 1e-9;

    private final List<ValidationMetricType> metrics;
    private final double relativeTolerance;
    private final double absoluteTolerance;

    /**
     * Creates a comparison of KS and WS without relative tolerance.
     */
    public ResourceDemandComparison() {
        this(DEFAULT_METRICS, 0.0, DEFAULT_ABSOLUTE_TOLERANCE);
    }

    /**
     * @param metrics the compared metric types (must not be empty)
     * @param relativeTolerance minimal relative change of a metric mean that counts as a difference
     *            (e.g. 0.01 = 1 %)
     * @param absoluteTolerance minimal absolute change of a metric mean that counts as a difference
     */
    public ResourceDemandComparison(List<ValidationMetricType> metrics, double relativeTolerance,
            double absoluteTolerance) {
        if (metrics == null || metrics.isEmpty()) {
            throw new IllegalArgumentException("At least one metric must be compared.");
        }
        if (relativeTolerance < 0 || absoluteTolerance < 0) {
            throw new IllegalArgumentException("Tolerances must not be negative.");
        }
        this.metrics = List.copyOf(metrics);
        this.relativeTolerance = relativeTolerance;
        this.absoluteTolerance = absoluteTolerance;
    }

    /** @return the compared metrics (lower values are better for all of them) */
    public List<ValidationMetricType> getMetrics() {
        return metrics;
    }

    /**
     * Compares the candidate results with the baseline results.
     *
     * @param baseline validation results of the baseline simulation
     * @param candidate validation results of the candidate simulation
     * @param pointFilter selects the validation points to consider ({@code null} = all)
     * @return the outcome
     */
    public Outcome compare(ValidationData baseline, ValidationData candidate, Predicate<ValidationPoint> pointFilter) {
        Predicate<ValidationPoint> filter = pointFilter == null ? p -> true : pointFilter;
        List<PointComparison> points = new ArrayList<>();

        if (baseline != null && candidate != null && !baseline.isEmpty() && !candidate.isEmpty()) {
            Map<String, ValidationPoint> baselinePoints = new HashMap<>();
            for (ValidationPoint p : baseline.getValidationPoints()) {
                if (p.getId() != null && filter.test(p)) {
                    baselinePoints.put(p.getId(), p);
                }
            }
            for (ValidationPoint candidatePoint : candidate.getValidationPoints()) {
                if (candidatePoint.getId() == null || !filter.test(candidatePoint)) {
                    continue;
                }
                ValidationPoint baselinePoint = baselinePoints.get(candidatePoint.getId());
                if (baselinePoint == null) {
                    continue;
                }
                PointComparison comparison = comparePoint(baselinePoint, candidatePoint);
                if (comparison != null) {
                    points.add(comparison);
                }
            }
        }

        if (points.isEmpty()) {
            return new Outcome(Verdict.INSUFFICIENT_DATA, List.of(), List.of());
        }

        List<MetricSummary> summaries = new ArrayList<>();
        boolean anyBetter = false;
        boolean anyWorse = false;
        for (ValidationMetricType type : metrics) {
            double baselineSum = 0;
            double candidateSum = 0;
            double improvementSum = 0;
            for (PointComparison p : points) {
                baselineSum += p.getBaselineValues().get(type);
                candidateSum += p.getCandidateValues().get(type);
                improvementSum += p.getImprovements().get(type);
            }
            int n = points.size();
            double baselineMean = baselineSum / n;
            double candidateMean = candidateSum / n;
            double meanImprovement = improvementSum / n;
            double tolerance = absoluteTolerance
                    + relativeTolerance * Math.max(Math.abs(baselineMean), Math.abs(candidateMean));
            Verdict metricVerdict;
            if (meanImprovement > tolerance) {
                metricVerdict = Verdict.CANDIDATE_BETTER;
                anyBetter = true;
            } else if (meanImprovement < -tolerance) {
                metricVerdict = Verdict.CANDIDATE_WORSE;
                anyWorse = true;
            } else {
                metricVerdict = Verdict.EQUIVALENT;
            }
            summaries.add(new MetricSummary(type, baselineMean, candidateMean, meanImprovement, metricVerdict));
        }

        Verdict verdict = anyWorse ? Verdict.CANDIDATE_WORSE
                : anyBetter ? Verdict.CANDIDATE_BETTER : Verdict.EQUIVALENT;
        return new Outcome(verdict, points, summaries);
    }

    /**
     * @return the comparison of a point, or {@code null} if a compared metric is missing or not finite
     */
    private PointComparison comparePoint(ValidationPoint baselinePoint, ValidationPoint candidatePoint) {
        Map<ValidationMetricType, Double> baselineValues = new EnumMap<>(ValidationMetricType.class);
        Map<ValidationMetricType, Double> candidateValues = new EnumMap<>(ValidationMetricType.class);
        Map<ValidationMetricType, Double> improvements = new EnumMap<>(ValidationMetricType.class);
        for (ValidationMetricType type : metrics) {
            DoubleMetricValue base = findMetric(baselinePoint, type);
            DoubleMetricValue cand = findMetric(candidatePoint, type);
            if (base == null || cand == null || !Double.isFinite(base.getDoubleValue())
                    || !Double.isFinite(cand.getDoubleValue())) {
                return null;
            }
            baselineValues.put(type, base.getDoubleValue());
            candidateValues.put(type, cand.getDoubleValue());
            // > 0 means that the candidate is better w.r.t. the metric's own ordering
            improvements.put(type, cand.compare(base));
        }
        String measuringPoint = candidatePoint.getMeasuringPoint() == null ? null
                : candidatePoint.getMeasuringPoint().getStringRepresentation();
        return new PointComparison(candidatePoint.getId(), candidatePoint.getServiceId(), measuringPoint,
                baselineValues, candidateValues, improvements);
    }

    private static DoubleMetricValue findMetric(ValidationPoint point, ValidationMetricType type) {
        if (point.getMetricValues() == null) {
            return null;
        }
        for (ValidationMetricValue value : point.getMetricValues()) {
            if (value instanceof DoubleMetricValue && value.type() == type) {
                return (DoubleMetricValue) value;
            }
        }
        return null;
    }

    /** Result of a comparison. */
    public static final class Outcome {
        private final Verdict verdict;
        private final List<PointComparison> points;
        private final List<MetricSummary> metricSummaries;

        Outcome(Verdict verdict, List<PointComparison> points, List<MetricSummary> metricSummaries) {
            this.verdict = verdict;
            this.points = Collections.unmodifiableList(points);
            this.metricSummaries = Collections.unmodifiableList(metricSummaries);
        }

        /** @return the overall verdict over all compared metrics */
        public Verdict getVerdict() {
            return verdict;
        }

        /** @return the metric values of every validation point found in both simulations */
        public List<PointComparison> getPoints() {
            return points;
        }

        /** @return per metric: mean over all compared points in both simulations and its verdict */
        public List<MetricSummary> getMetricSummaries() {
            return metricSummaries;
        }
    }

    /** Metric values of one validation point in both simulations. */
    public static final class PointComparison {
        private final String pointId;
        private final String serviceId;
        private final String measuringPoint;
        private final Map<ValidationMetricType, Double> baselineValues;
        private final Map<ValidationMetricType, Double> candidateValues;
        private final Map<ValidationMetricType, Double> improvements;

        PointComparison(String pointId, String serviceId, String measuringPoint,
                Map<ValidationMetricType, Double> baselineValues, Map<ValidationMetricType, Double> candidateValues,
                Map<ValidationMetricType, Double> improvements) {
            this.pointId = pointId;
            this.serviceId = serviceId;
            this.measuringPoint = measuringPoint;
            this.baselineValues = Collections.unmodifiableMap(baselineValues);
            this.candidateValues = Collections.unmodifiableMap(candidateValues);
            this.improvements = Collections.unmodifiableMap(improvements);
        }

        public String getPointId() {
            return pointId;
        }

        public String getServiceId() {
            return serviceId;
        }

        public String getMeasuringPoint() {
            return measuringPoint;
        }

        public Map<ValidationMetricType, Double> getBaselineValues() {
            return baselineValues;
        }

        public Map<ValidationMetricType, Double> getCandidateValues() {
            return candidateValues;
        }

        /** Positive values mean that the candidate is closer to the monitoring data. */
        public Map<ValidationMetricType, Double> getImprovements() {
            return improvements;
        }
    }

    /** Aggregated values of one metric over all compared points. */
    public static final class MetricSummary {
        private final ValidationMetricType metric;
        private final double baselineMean;
        private final double candidateMean;
        private final double meanImprovement;
        private final Verdict verdict;

        MetricSummary(ValidationMetricType metric, double baselineMean, double candidateMean,
                double meanImprovement, Verdict verdict) {
            this.metric = metric;
            this.baselineMean = baselineMean;
            this.candidateMean = candidateMean;
            this.meanImprovement = meanImprovement;
            this.verdict = verdict;
        }

        public ValidationMetricType getMetric() {
            return metric;
        }

        public double getBaselineMean() {
            return baselineMean;
        }

        public double getCandidateMean() {
            return candidateMean;
        }

        /** Positive values mean that the candidate is closer to the monitoring data. */
        public double getMeanImprovement() {
            return meanImprovement;
        }

        public Verdict getVerdict() {
            return verdict;
        }

        @Override
        public String toString() {
            return String.format(java.util.Locale.US, "%s: baseline=%.6f, candidate=%.6f, improvement=%.6f (%s)",
                    metric, baselineMean, candidateMean, meanImprovement, verdict);
        }
    }
}
