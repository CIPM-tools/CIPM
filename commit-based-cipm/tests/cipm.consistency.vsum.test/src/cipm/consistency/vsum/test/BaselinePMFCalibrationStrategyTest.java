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
import org.palladiosimulator.pcm.repository.Repository;
import org.palladiosimulator.pcm.seff.InternalAction;

import cipm.consistency.cpr.measurementshelper.MeasurementsHelper;
import cipm.consistency.cpr.measurementshelper.PMFMeasurementsHelper;

/**
 * Baseline integration test for the PMF calibration strategy.
 *
 * <p>Uses very small window size and trigger time so that every single
 * {@link cipm.consistency.measurements.InternalActionRecord} triggers a PCM update
 * and only the current record is analysed.</p>
 *
 * @author Manar Mazkatli
 */
public class BaselinePMFCalibrationStrategyTest extends AbstractBlockProcessingTest {

    private static final Logger LOGGER = Logger.getLogger(BaselinePMFCalibrationStrategyTest.class);

    private static final Path TEST_RESULTS_PATH = Path.of("testData", "baselinePmfCalibrationTest_results");
    private static final String TEASTORE_MONITORING_PATH = "testData" + File.separator + "kieker";

    private static final long WINDOW_SIZE_MS = 1L;
    private static final long TRIGGER_TIME_MS = 1L;
    private static final long GRANULARITY_MS = 1L;

    private PMFMeasurementsHelper pmfHelper;

    @Override
    protected Path getTestResultsPath() { return TEST_RESULTS_PATH; }

    @Override
    protected String getMonitoringPath() { return TEASTORE_MONITORING_PATH; }

    @Override
    protected String getTestTitle() {
        return "BASELINE PMF CALIBRATION STRATEGY TEST";
    }

    @Override
    protected String getStrategyDescription() {
        return "Strategy: PMFMeasurementsHelper (baseline - every record triggers update)\n"
            + "Window: " + WINDOW_SIZE_MS + "ms, Trigger: " + TRIGGER_TIME_MS
            + "ms, Granularity: " + GRANULARITY_MS + "ms";
    }

    @Override
    protected void configureMeasurementsHelper() {
        pmfHelper = new PMFMeasurementsHelper(WINDOW_SIZE_MS, TRIGGER_TIME_MS, GRANULARITY_MS);
        MeasurementsHelper.setImplementation(pmfHelper);
        LOGGER.info("Baseline PMF calibration strategy configured: window=" + WINDOW_SIZE_MS
            + "ms, trigger=" + TRIGGER_TIME_MS + "ms, granularity=" + GRANULARITY_MS + "ms");
    }

    @Override
    protected void printBlockStatus(int blockIdx) {
        int pmfActions = pmfHelper.getPMFSize("*") >= 0 ? countActionsWithPMF() : 0;
        System.out.println("  PMF: " + pmfActions + " actions tracked so far");
    }

    @Override
    protected void printStrategyResults() {
        printPMFResults();
    }

    @Override
    protected void additionalVerification() {
        int actionsWithPMF = countActionsWithPMF();
        System.out.println("Actions with PMF: " + actionsWithPMF);
    }

    private void printPMFResults() {
        Repository repo = pcmFacade.getInMemoryPCM().getRepository();
        if (repo == null) {
            System.out.println("  No PCM Repository available");
            return;
        }

        System.out.println("PMF Distributions per InternalAction:");
        System.out.println("--------------------------------------");

        int count = 0;
        for (var component : repo.getComponents__Repository()) {
            var iter = component.eAllContents();
            while (iter.hasNext()) {
                EObject obj = iter.next();
                if (obj instanceof InternalAction) {
                    InternalAction action = (InternalAction) obj;
                    String actionId = action.getId();
                    String pmfSpec = pmfHelper.getResourceDemandSpecification(actionId);

                    if (pmfSpec != null) {
                        count++;
                        double expectedValue = pmfHelper.getExpectedValue(actionId);
                        int observations = pmfHelper.getPMFTotalObservations(actionId);
                        int distinctValues = pmfHelper.getPMFSize(actionId);

                        System.out.println("  Action: " + action.getEntityName()
                            + " (ID: " + actionId + ")");
                        System.out.println("    Observations: " + observations
                            + ", Distinct values: " + distinctValues);
                        System.out.println("    Expected value: "
                            + String.format("%.2f ns (%.2f ms)", expectedValue, expectedValue / 1_000_000.0));
                        System.out.println("    StoEx: " + pmfSpec);
                        System.out.println();
                    }
                }
            }
        }

        if (count == 0) {
            System.out.println("  No PMF data generated for PCM InternalActions.");
        }
        System.out.println("Total actions with PMF: " + count);
    }

    private int countActionsWithPMF() {
        Repository repo = pcmFacade.getInMemoryPCM().getRepository();
        if (repo == null) return 0;

        int count = 0;
        for (var component : repo.getComponents__Repository()) {
            var iter = component.eAllContents();
            while (iter.hasNext()) {
                EObject obj = iter.next();
                if (obj instanceof InternalAction) {
                    String spec = pmfHelper.getResourceDemandSpecification(((InternalAction) obj).getId());
                    if (spec != null) count++;
                }
            }
        }
        return count;
    }
}
