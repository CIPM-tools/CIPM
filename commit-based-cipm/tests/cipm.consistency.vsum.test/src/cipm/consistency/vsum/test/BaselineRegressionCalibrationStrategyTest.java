/*******************************************************************************
 * Copyright (c) 2025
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
package cipm.consistency.vsum.test;

import java.io.File;
import java.nio.file.Path;

import org.apache.log4j.Logger;
import org.eclipse.emf.ecore.EObject;
import org.palladiosimulator.pcm.seff.InternalAction;

import cipm.consistency.cpr.measurementshelper.MeasurementsHelper;
import cipm.consistency.cpr.measurementshelper.RegressionMeasurementsHelper;

/**
 * Baseline integration test for the Exponential Moving Average (EMA) regression
 * calibration strategy.
 *
 * <p>Uses very small window size and trigger time so that every single
 * {@link cipm.consistency.measurements.InternalActionRecord} triggers a PCM update
 * and only the current record is analysed.</p>
 *
 * @author Manar Mazkatli
 */
public class BaselineRegressionCalibrationStrategyTest extends AbstractBlockProcessingTest {

    private static final Logger LOGGER = Logger.getLogger(BaselineRegressionCalibrationStrategyTest.class);

    private static final Path TEST_RESULTS_PATH = Path.of("testData", "baselineRegressionCalibrationTest_results");
    private static final String TEASTORE_MONITORING_PATH = "testData" + File.separator + "kieker";

    private static final long WINDOW_SIZE_MS = 1L;
    private static final long TRIGGER_TIME_MS = 1L;
    private static final double ALPHA = 0.3;

    private RegressionMeasurementsHelper regressionHelper;

    @Override
    protected Path getTestResultsPath() { return TEST_RESULTS_PATH; }

    @Override
    protected String getMonitoringPath() { return TEASTORE_MONITORING_PATH; }

    @Override
    protected String getTestTitle() {
        return "BASELINE REGRESSION (EMA) CALIBRATION STRATEGY TEST";
    }

    @Override
    protected String getStrategyDescription() {
        return "Strategy: RegressionMeasurementsHelper (baseline - every record triggers update)\n"
            + "Window: " + WINDOW_SIZE_MS + "ms, Trigger: " + TRIGGER_TIME_MS
            + "ms, Alpha: " + ALPHA;
    }

    @Override
    protected void configureMeasurementsHelper() {
        regressionHelper = new RegressionMeasurementsHelper(WINDOW_SIZE_MS, TRIGGER_TIME_MS, ALPHA);
        MeasurementsHelper.setImplementation(regressionHelper);
        LOGGER.info("Baseline regression calibration strategy configured: window=" + WINDOW_SIZE_MS
            + "ms, trigger=" + TRIGGER_TIME_MS + "ms, alpha=" + ALPHA);
    }

    @Override
    protected void printBlockStatus(int blockIdx) {
        int trackedActions = regressionHelper.getAllEstimates().size();
        System.out.println("  Regression: " + trackedActions + " actions tracked so far");
    }

    @Override
    protected void printStrategyResults() {
        System.out.println("Alpha (smoothing factor): " + ALPHA);
        System.out.println();

        var repo = pcmFacade.getInMemoryPCM().getRepository();
        if (repo == null) {
            System.out.println("  No PCM Repository available");
            return;
        }

        System.out.println("Regression Estimates per InternalAction:");
        System.out.println("-----------------------------------------");

        int count = 0;
        for (var component : repo.getComponents__Repository()) {
            var iter = component.eAllContents();
            while (iter.hasNext()) {
                EObject obj = iter.next();
                if (obj instanceof InternalAction) {
                    InternalAction action = (InternalAction) obj;
                    String actionId = action.getId();
                    double estimate = regressionHelper.getEstimate(actionId);

                    if (!Double.isNaN(estimate)) {
                        count++;
                        int observations = regressionHelper.getObservationCount(actionId);
                        System.out.println("  Action: " + action.getEntityName()
                            + " (ID: " + actionId + ")");
                        System.out.println("    Observations: " + observations);
                        System.out.println("    Smoothed estimate: "
                            + String.format("%.2f ns (%.2f ms)", estimate, estimate / 1_000_000.0));
                        System.out.println();
                    }
                }
            }
        }

        if (count == 0) {
            System.out.println("  No regression data generated for PCM InternalActions.");
        }
        System.out.println("Total actions with regression data: " + count);
    }
}
