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
package cipm.consistency.cpr.measurementshelper;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Converts measured times into the time unit of PCM resource demands.
 *
 * <p>Kieker measures response times in nanoseconds, while the resource demands in the PCM are
 * specified in milliseconds (processing rate 1, and the self-validation compares the simulated
 * response times in milliseconds). The measurements helpers estimate in nanoseconds; every value
 * written into a PCM specification has to be converted with this class.</p>
 *
 * @author Manar Mazkatli
 */
public final class ResourceDemandUnits {

    /** Nanoseconds per PCM time unit (millisecond). */
    public static final double NANOS_PER_PCM_TIME_UNIT = 1_000_000.0;

    /** Decimal places kept in a specification (1 ns resolution). */
    private static final int SCALE = 6;

    private ResourceDemandUnits() {
    }

    /**
     * @param nanos a time in nanoseconds
     * @return the time in the PCM time unit (milliseconds)
     */
    public static double toPcmTimeUnit(double nanos) {
        return nanos / NANOS_PER_PCM_TIME_UNIT;
    }

    /**
     * @param nanos a time in nanoseconds
     * @return the time in the PCM time unit as a plain StoEx number (e.g. {@code 1.172172})
     */
    public static String toPcmSpecification(double nanos) {
        return BigDecimal.valueOf(toPcmTimeUnit(nanos)).setScale(SCALE, RoundingMode.HALF_UP).stripTrailingZeros()
            .toPlainString();
    }
}
