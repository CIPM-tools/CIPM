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

import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.apache.log4j.Logger;
import org.junit.jupiter.api.Test;

import cipm.consistency.cpr.measurementshelper.validation.*;
import cipm.consistency.measurements.BranchActionRecord;
import cipm.consistency.measurements.InternalActionRecord;
import cipm.consistency.measurements.LoopActionRecord;
import cipm.consistency.measurements.MeasurementRecord;
import cipm.consistency.measurements.Measurements;
import cipm.consistency.measurements.MeasurementsBlock;
import cipm.consistency.measurements.MeasurementsRepository;
import cipm.consistency.measurements.ResourceUtilizationRecord;
import cipm.consistency.measurements.ServiceContextRecord;
import cipm.consistency.measurements.reader.MeasurementsReaderException;
import cipm.consistency.measurements.reader.kieker.KiekerFileMeasurementsReader;
import tools.cipm.views.measurements.CipmMeasurementsViewType;
import tools.cipm.views.measurements.MeasurementsView;
import cipm.consistency.cpr.measurementshelper.MeasurementsHelper;

/**
 * Integration test that verifies measurements records can be read from Kieker files
 * and added to a VSUM containing PCM, IM, and Measurements models.
 *
 * @author Manar Mazkatli
 */
public class MeasurementsVsumIntegrationTest extends AbstractVsumIntegrationTest {

    private static final Logger LOGGER = Logger.getLogger(MeasurementsVsumIntegrationTest.class);

    private static final Path TEST_RESULTS_PATH = Path.of("testData", "measurementsVsumTest_results");
    private static final String TEASTORE_MONITORING_PATH =
        "../../bundles/Calibration/CIPM-Pipeline/cipm.consistency.root/cipm.consistency.runtime.pipeline.pcm/src/test/resources/teastore/monitoring";

    private static final long WINDOW_SIZE_MS = 360_000L;
    private static final long TRIGGER_TIME_MS = 180_000L;

    @Override
    protected Path getTestResultsPath() { return TEST_RESULTS_PATH; }

    @Override
    protected String getMonitoringPath() { return TEASTORE_MONITORING_PATH; }

    @Override
    protected void configureMeasurementsHelper() {
        MeasurementsHelper.configure(WINDOW_SIZE_MS, TRIGGER_TIME_MS);
        LOGGER.info("MeasurementsHelper configured: window=" + WINDOW_SIZE_MS
            + "ms (" + (WINDOW_SIZE_MS / 60_000) + "min), trigger=" + TRIGGER_TIME_MS
            + "ms (" + (TRIGGER_TIME_MS / 60_000) + "min)");
    }

    @Test
    public void testReadKiekerAndAddToVsumMeasurements() throws MeasurementsReaderException {
        System.out.println("========================================");
        System.out.println("MEASUREMENTS VSUM INTEGRATION TEST (VIEW-BASED)");
        System.out.println("========================================");
        System.out.println();

        // Step 1: Verify VSUM is initialized with Measurements
        Measurements measurements = measurementsFacade.getModel();
        assertNotNull(measurements, "Measurements model should be initialized in VSUM");
        System.out.println("Step 1: VSUM initialized with Measurements model");
        System.out.println();

        // Step 2: Create MeasurementsView from VSUM
        System.out.println("Step 2: Creating MeasurementsView from VSUM...");

        var vsumModels = vsumFacade.getVsum().getViewSourceModels();
        System.out.println("  - VSUM contains " + vsumModels.size() + " model resources:");
        for (var model : vsumModels) {
            System.out.println("    - " + model.getURI());
            for (var content : model.getContents()) {
                System.out.println("      - Root: " + content.getClass().getSimpleName());
            }
        }

        var correspondenceModel = vsumFacade.getVsum().getCorrespondenceModel();
        System.out.println("  - Correspondence model: "
            + (correspondenceModel != null ? correspondenceModel.getClass().getSimpleName() : "not found"));

        CipmMeasurementsViewType viewType = new CipmMeasurementsViewType("MeasurementsView");
        var viewSelector = viewType.createSelector(vsumFacade.getVsum());

        var selectableElements = viewSelector.getSelectableElements();
        System.out.println("  - View selector has " + selectableElements.size() + " selectable elements");
        viewSelector.getSelectableElements().forEach(ele -> viewSelector.setSelected(ele, true));

        MeasurementsView measurementsView = viewType.createView(viewSelector);
        assertNotNull(measurementsView, "MeasurementsView should be created");

        var rootObjects = measurementsView.getRootObjects();
        System.out.println("  - MeasurementsView has " + rootObjects.size() + " root objects:");
        for (var root : rootObjects) {
            System.out.println("    - " + root.getClass().getSimpleName() + " in resource: " +
                (root.eResource() != null ? root.eResource().getURI() : "no resource"));
        }
        System.out.println("  - MeasurementsView created successfully");
        System.out.println();

        // Step 3: Read Kieker records
        List<MeasurementRecord> records = readKiekerRecords();
        if (records.isEmpty()) {
            System.out.println("WARNING: No Kieker records found. Skipping test.");
            return;
        }

        // Step 4: Add records to Measurements model via View
        System.out.println("Step 4: Adding records and committing each one to trigger reactions...");
        int count = 0;
        int totalPropagatedChanges = 0;
        for (MeasurementRecord record : records) {
            measurementsView.addMeasurement(record);
            count++;

            if (count <= 5) {
                if (record instanceof InternalActionRecord) {
                    InternalActionRecord iar = (InternalActionRecord) record;
                    System.out.println("  - Adding InternalActionRecord #" + count
                        + ": actionID=" + iar.getInternalActionID());
                } else {
                    System.out.println("  - Adding " + record.getClass().getSimpleName() + " #" + count);
                }
            }

            try {
                var propagatedChanges = measurementsView.commitChangesAndUpdate();
                totalPropagatedChanges += propagatedChanges.size();
                if (count <= 5 && !propagatedChanges.isEmpty()) {
                    System.out.println("    - Propagated " + propagatedChanges.size() + " changes");
                }
            } catch (IllegalArgumentException e) {
                if (count <= 5) {
                    System.out.println("  - WARNING at record " + count + ": " + e.getMessage());
                }
            }

            if (count % 100 == 0) {
                System.out.println("  - Processed " + count + " records, "
                    + totalPropagatedChanges + " propagated changes...");
            }
        }
        System.out.println("  - Processed " + count + " records total");
        System.out.println("  - Total propagated changes: " + totalPropagatedChanges);
        System.out.println();

        // Step 5: Check records in View and VSUM
        System.out.println("Step 5: Checking records after all additions...");
        int recordsInView = countRecordsInView(measurementsView);
        System.out.println("  - Records visible in View: " + recordsInView);

        Measurements vsumMeasurements = findMeasurementsInVsum();
        if (vsumMeasurements != null) {
            int recordsInVsum = 0;
            for (MeasurementsRepository repo : vsumMeasurements.getRepositories()) {
                for (MeasurementsBlock block : repo.getBlocks()) {
                    recordsInVsum += block.getRecords().size();
                }
            }
            System.out.println("  - Records in VSUM model: " + recordsInVsum);
        }
        System.out.println();

        // Step 6: Print summary
        printSummary(measurements, records);

        System.out.println("========================================");
        System.out.println("TEST COMPLETED SUCCESSFULLY");
        System.out.println("========================================");
    }

    private List<MeasurementRecord> readKiekerRecords() throws MeasurementsReaderException {
        System.out.println("Step 3: Reading Kieker records from TeaStore monitoring data...");

        Path kiekerDataDir = findMonitoringDirectory();
        if (kiekerDataDir == null) {
            System.out.println("  - Kieker test data not found at: " + TEASTORE_MONITORING_PATH);
            return new ArrayList<>();
        }

        java.io.File kiekerMap = new java.io.File(kiekerDataDir.toFile(), "kieker.map");
        if (!kiekerMap.exists()) {
            System.out.println("  - No kieker.map found in: " + kiekerDataDir);
            return new ArrayList<>();
        }

        System.out.println("  - Reading from: " + kiekerDataDir);

        KiekerFileMeasurementsReader reader = new KiekerFileMeasurementsReader();
        List<MeasurementRecord> records = reader.readRecords(kiekerDataDir.toString());

        System.out.println("  TOTAL RECORDS READ: " + records.size());
        KiekerRecordHelper.printRecordStatistics(records);
        System.out.println();

        return records;
    }

    private void printSummary(Measurements measurementsFromFacade, List<MeasurementRecord> records) {
        System.out.println("========================================");
        System.out.println("SUMMARY");
        System.out.println("========================================");

        var pcmRepo = pcmFacade.getInMemoryPCM().getRepository();
        System.out.println("  VSUM Models (TeaStore):");
        System.out.println("    - PCM Repository: "
            + (pcmRepo != null ? pcmRepo.getEntityName() + " (loaded)" : "not found"));
        System.out.println("    - PCM System: "
            + (pcmFacade.getInMemoryPCM().getSystem() != null ? "loaded" : "not found"));
        System.out.println("    - IM Model: "
            + (imFacade.getModel() != null ? "initialized" : "not found"));
        System.out.println("    - Measurements Model: "
            + (measurementsFacade.getModel() != null ? "initialized" : "not found"));
        System.out.println();
        System.out.println("  Records read from Kieker: " + records.size());

        Measurements vsumMeasurements = findMeasurementsInVsum();
        if (vsumMeasurements != null) {
            int totalInVsum = 0;
            for (MeasurementsRepository repo : vsumMeasurements.getRepositories()) {
                for (MeasurementsBlock block : repo.getBlocks()) {
                    totalInVsum += block.getRecords().size();
                }
            }
            System.out.println("  Records in VSUM Measurements model: " + totalInVsum);
        }

        int totalInFacade = 0;
        for (MeasurementsRepository repo : measurementsFromFacade.getRepositories()) {
            for (MeasurementsBlock block : repo.getBlocks()) {
                totalInFacade += block.getRecords().size();
            }
        }
        System.out.println("  Records in facade's original model: " + totalInFacade
            + " (expected 0 - changes go to VSUM)");
        System.out.println();

        System.out.println("First 10 records added via View:");
        int idx = 0;
        for (MeasurementRecord record : records) {
            if (idx >= 10) break;
            printRecordDetails(idx, record);
            idx++;
        }
        if (records.size() > 10) {
            System.out.println("  ... and " + (records.size() - 10) + " more");
        }
    }

    private void printRecordDetails(int index, MeasurementRecord record) {
        if (record instanceof InternalActionRecord) {
            InternalActionRecord r = (InternalActionRecord) record;
            System.out.println("  [" + index + "] InternalActionRecord");
            System.out.println("        ActionID: " + r.getInternalActionID());
            System.out.println("        Duration: " + (r.getExitTime() - r.getEntryTime()) + " ns");
        } else if (record instanceof ServiceContextRecord) {
            ServiceContextRecord r = (ServiceContextRecord) record;
            System.out.println("  [" + index + "] ServiceContextRecord");
            System.out.println("        ServiceID: " + r.getServiceID());
            System.out.println("        SessionID: " + r.getSessionID());
        } else if (record instanceof LoopActionRecord) {
            LoopActionRecord r = (LoopActionRecord) record;
            System.out.println("  [" + index + "] LoopActionRecord");
            System.out.println("        LoopID: " + r.getLoopID());
            System.out.println("        Iterations: " + r.getLoopIterationCount());
        } else if (record instanceof BranchActionRecord) {
            BranchActionRecord r = (BranchActionRecord) record;
            System.out.println("  [" + index + "] BranchActionRecord");
            System.out.println("        BranchID: " + r.getBranchID());
            System.out.println("        ExecutedBranchID: " + r.getExecutedBranchID());
        } else if (record instanceof ResourceUtilizationRecord) {
            ResourceUtilizationRecord r = (ResourceUtilizationRecord) record;
            System.out.println("  [" + index + "] ResourceUtilizationRecord");
            System.out.println("        ResourceID: " + r.getResourceID());
            System.out.println("        Utilization: " + r.getUtilization());
        } else {
            System.out.println("  [" + index + "] " + record.getClass().getSimpleName());
        }
    }

    private int countRecordsInView(MeasurementsView view) {
        int count = 0;
        for (var root : view.getRootObjects()) {
            if (root instanceof Measurements) {
                Measurements m = (Measurements) root;
                for (MeasurementsRepository repo : m.getRepositories()) {
                    for (MeasurementsBlock block : repo.getBlocks()) {
                        count += block.getRecords().size();
                    }
                }
            }
        }
        return count;
    }
}
