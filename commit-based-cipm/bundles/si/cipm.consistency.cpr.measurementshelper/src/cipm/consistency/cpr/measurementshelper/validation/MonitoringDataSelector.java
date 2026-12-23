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

import java.util.Collection;
import java.util.List;
import java.util.OptionalLong;
import java.util.stream.Collectors;

import cipm.consistency.bridge.monitoring.records.PCMContextRecord;
import cipm.consistency.bridge.monitoring.records.ResourceUtilizationRecord;
import cipm.consistency.bridge.monitoring.records.ResponseTimeRecord;
import cipm.consistency.bridge.monitoring.records.ServiceCallRecord;

/**
 * Selects the monitoring data that is available at a validation time point.
 *
 * <p>All timestamps are Kieker record times in nanoseconds, i.e. the same time base as
 * {@code InternalActionRecord#getExitTime()}, which is used as validation time point.</p>
 *
 * <p>A record is only considered available if it was completely observed at the validation
 * time point:
 * <ul>
 *   <li>{@link ServiceCallRecord}: its exit time is not after the validation time point (a call
 *       that is still running has no response time yet).</li>
 *   <li>{@link ResourceUtilizationRecord}: its timestamp is not after the validation time point.</li>
 *   <li>{@link ResponseTimeRecord}: its stop time is not after the validation time point.</li>
 *   <li>All other record types do not carry an observation time and are excluded, because it cannot be
 *       guaranteed that they do not stem from the future. They are not used by the validation metrics
 *       ({@code MonitoringDataEnrichment} only evaluates service calls and resource utilizations).</li>
 * </ul>
 * </p>
 *
 * @author Manar Mazkatli
 */
public final class MonitoringDataSelector {

    private MonitoringDataSelector() {
        // Utility class
    }

    /**
     * Returns the time at which the given record was completely observed.
     *
     * @param record the monitoring record
     * @return the observation time in nanoseconds, or empty if the record type carries no usable time
     */
    public static OptionalLong observationTime(PCMContextRecord record) {
        if (record instanceof ServiceCallRecord) {
            return OptionalLong.of(((ServiceCallRecord) record).getExitTime());
        } else if (record instanceof ResourceUtilizationRecord) {
            return OptionalLong.of(((ResourceUtilizationRecord) record).getTimestamp());
        } else if (record instanceof ResponseTimeRecord) {
            return OptionalLong.of(((ResponseTimeRecord) record).getStopTime());
        }
        return OptionalLong.empty();
    }

    /**
     * Selects all records that were completely observed up to (and including) the validation time point.
     * The relative order of the records is preserved.
     *
     * @param records all known monitoring records
     * @param validationTimeNs the validation time point in nanoseconds
     * @return an unmodifiable list of the selected records
     */
    public static List<PCMContextRecord> selectUpTo(Collection<? extends PCMContextRecord> records,
            long validationTimeNs) {
        if (records == null || records.isEmpty()) {
            return List.of();
        }
        return records.stream()
            .filter(r -> r != null)
            .filter(r -> {
                OptionalLong time = observationTime(r);
                return time.isPresent() && time.getAsLong() <= validationTimeNs;
            })
            .collect(Collectors.collectingAndThen(Collectors.toList(), List::copyOf));
    }

    /**
     * Counts the service call records, which are the basis of the service-level validation metrics.
     *
     * @param records the records
     * @return the number of {@link ServiceCallRecord}s
     */
    public static long countServiceCalls(Collection<? extends PCMContextRecord> records) {
        return records == null ? 0 : records.stream().filter(ServiceCallRecord.class::isInstance).count();
    }
}
