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
import java.util.OptionalLong;

import cipm.consistency.bridge.monitoring.records.PCMContextRecord;

/**
 * Compact, serializable (bean-style) record of one comparative self-validation run. It contains no
 * simulation results or monitoring records and is meant for analysing the model accuracy over time.
 *
 * @author Manar Mazkatli
 */
public class ResourceDemandValidationHistoryEntry {

    private final long sequenceNumber;
    private final String internalActionId;
    private final long validationTimeNs;
    private final String oldSpecification;
    private final String candidateSpecification;
    private final String acceptedSpecification;
    private final ResourceDemandValidationResult.Decision decision;
    private final String reason;
    private final int monitoringRecordCount;
    private final long serviceCallRecordCount;
    private final Long latestMonitoringTimeNs;
    private final int comparedPointCount;
    private final List<ResourceDemandComparison.MetricSummary> metricSummaries;
    private final long durationMs;

    ResourceDemandValidationHistoryEntry(ResourceDemandValidationResult result) {
        this.sequenceNumber = result.getSequenceNumber();
        this.internalActionId = result.getInternalActionId();
        this.validationTimeNs = result.getValidationTimeNs();
        this.oldSpecification = result.getOldSpecification();
        this.candidateSpecification = result.getCandidateSpecification();
        this.acceptedSpecification = result.getAcceptedSpecification();
        this.decision = result.getDecision();
        this.reason = result.getReason();
        List<PCMContextRecord> monitoring = result.getMonitoringData();
        this.monitoringRecordCount = monitoring.size();
        this.serviceCallRecordCount = MonitoringDataSelector.countServiceCalls(monitoring);
        this.latestMonitoringTimeNs = monitoring.stream()
            .map(MonitoringDataSelector::observationTime)
            .filter(OptionalLong::isPresent)
            .map(OptionalLong::getAsLong)
            .max(Long::compare)
            .orElse(null);
        this.comparedPointCount = result.getComparison() == null ? 0 : result.getComparison().getPoints().size();
        this.metricSummaries = result.getComparison() == null ? List.of()
                : result.getComparison().getMetricSummaries();
        this.durationMs = result.getDurationMs();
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

    public String getAcceptedSpecification() {
        return acceptedSpecification;
    }

    public ResourceDemandValidationResult.Decision getDecision() {
        return decision;
    }

    public String getReason() {
        return reason;
    }

    public int getMonitoringRecordCount() {
        return monitoringRecordCount;
    }

    public long getServiceCallRecordCount() {
        return serviceCallRecordCount;
    }

    /** @return the latest observation time of the used monitoring data (never after the validation time) */
    public Long getLatestMonitoringTimeNs() {
        return latestMonitoringTimeNs;
    }

    public int getComparedPointCount() {
        return comparedPointCount;
    }

    public List<ResourceDemandComparison.MetricSummary> getMetricSummaries() {
        return metricSummaries;
    }

    public long getDurationMs() {
        return durationMs;
    }
}
