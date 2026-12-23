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
import java.util.Collection;
import java.util.List;

import cipm.consistency.bridge.monitoring.records.PCMContextRecord;

/**
 * Monitoring data source backed by an in-memory collection of records (e.g. Kieker records read from
 * disk). Records can be added incrementally as they arrive; every query only returns the records that
 * were observed up to the requested validation time point (see {@link MonitoringDataSelector}).
 *
 * @author Manar Mazkatli
 */
public class InMemoryMonitoringDataSource implements IValidationMonitoringDataSource {

    private final List<PCMContextRecord> records = new ArrayList<>();

    /** Creates an empty data source; records are added with {@link #addRecords(Collection)}. */
    public InMemoryMonitoringDataSource() {
    }

    /** @param records the initially available monitoring records (may be {@code null}) */
    public InMemoryMonitoringDataSource(Collection<? extends PCMContextRecord> records) {
        addRecords(records);
    }

    /**
     * Adds newly observed records. The order does not matter: the records are filtered by their time
     * stamps for every validation time point.
     *
     * @param newRecords the records to add (may be {@code null})
     */
    public synchronized void addRecords(Collection<? extends PCMContextRecord> newRecords) {
        if (newRecords != null) {
            records.addAll(newRecords);
        }
    }

    /** @return the number of all stored records, independent of any validation time point */
    public synchronized int size() {
        return records.size();
    }

    @Override
    public synchronized List<PCMContextRecord> getRecordsUpTo(long validationTimeNs) {
        return MonitoringDataSelector.selectUpTo(records, validationTimeNs);
    }
}
