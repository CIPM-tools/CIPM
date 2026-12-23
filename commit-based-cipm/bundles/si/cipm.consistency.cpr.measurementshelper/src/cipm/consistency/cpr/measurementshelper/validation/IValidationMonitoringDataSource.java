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

/**
 * Provides the monitoring data against which simulation results are validated.
 *
 * @author Manar Mazkatli
 */
@FunctionalInterface
public interface IValidationMonitoringDataSource {

    /**
     * Returns the monitoring records that were completely observed up to (and including) the given
     * validation time point. Implementations must never return records observed after that time point.
     *
     * @param validationTimeNs the validation time point in nanoseconds (Kieker record time)
     * @return the available records, never {@code null}
     */
    List<PCMContextRecord> getRecordsUpTo(long validationTimeNs);
}
