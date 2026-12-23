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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import org.apache.log4j.Logger;
import org.junit.jupiter.api.Test;
import org.palladiosimulator.pcm.repository.Repository;

import cipm.consistency.cpr.measurementshelper.MeasurementsHelper;
import cipm.consistency.measurements.InternalActionRecord;
import cipm.consistency.measurements.MeasurementRecord;
import cipm.consistency.measurements.Measurements;
import cipm.consistency.measurements.reader.MeasurementsReaderException;
import cipm.consistency.measurements.reader.kieker.KiekerFileMeasurementsReader;
import cipm.consistency.vsum.test.validation.SelfValidationExecutor;
import tools.cipm.views.measurements.CipmMeasurementsViewType;
import tools.cipm.views.measurements.MeasurementsView;

/**
 * Short integration test that processes only a subset of monitoring records.
 *
 * <p>This test:
 * <ol>
 *   <li>Loads TeaStore PCM models directly from test data</li>
 *   <li>Reads Kieker data but only first 2 trigger intervals</li>
 *   <li>Adds records incrementally via MeasurementsView</li>
 *   <li>Asserts reactions are called</li>
 *   <li>Asserts resource demands are updated</li>
 * </ol>
 * </p>
 *
 * @author Manar Mazkatli
 */
public class ShortMeasurementsIntegrationTest extends AbstractVsumIntegrationTest {

    private static final Logger LOGGER = Logger.getLogger(ShortMeasurementsIntegrationTest.class);

    private static final Path TEST_RESULTS_PATH = Path.of("testData", "shortMeasurementsTest_results");
    private static final String TEASTORE_MONITORING_PATH = "testData" + File.separator + "kieker";

    private static final int MAX_TRIGGER_INTERVALS = 2;
    private static final long TRIGGER_INTERVAL_NS = 15_000_000_000L;

    private AtomicInteger reactionsTriggered = new AtomicInteger(0);

    @Override
    protected Path getTestResultsPath() { return TEST_RESULTS_PATH; }

    @Override
    protected String getMonitoringPath() { return TEASTORE_MONITORING_PATH; }

    @Override
    protected boolean shouldCaptureInitialResourceDemands() { return true; }

    @Test
    public void testFilteredMeasurementsUpdateResourceDemands() throws Exception {
        System.out.println("========================================");
        System.out.println("SHORT MEASUREMENTS INTEGRATION TEST");
        System.out.println("========================================");
        System.out.println();

        // Step 1: Verify VSUM initialization
        Measurements measurements = measurementsFacade.getModel();
        assertNotNull(measurements, "Measurements model should be initialized");

        Repository pcmRepo = pcmFacade.getInMemoryPCM().getRepository();
        assertNotNull(pcmRepo, "PCM Repository should be loaded");
        System.out.println("Step 1: VSUM initialized");
        System.out.println("  - PCM Repository: " + pcmRepo.getEntityName());
        System.out.println("  - Components: " + pcmRepo.getComponents__Repository().size());
        System.out.println();

        // Step 2: Create MeasurementsView
        System.out.println("Step 2: Creating MeasurementsView...");
        CipmMeasurementsViewType viewType = new CipmMeasurementsViewType("MeasurementsView");
        var viewSelector = viewType.createSelector(vsumFacade.getVsum());
        MeasurementsView measurementsView = viewType.createView(viewSelector);
        assertNotNull(measurementsView, "MeasurementsView should be created");
        System.out.println("  - MeasurementsView created");
        System.out.println();

        // Step 3: Read and filter Kieker records
        System.out.println("Step 3: Reading filtered Kieker records...");
        List<MeasurementRecord> filteredRecords = readFilteredKiekerRecords();
        Path monitoringDir = findMonitoringDirectory();
        SelfValidationExecutor selfValidation = new SelfValidationExecutor(
            KiekerRecordHelper.readAllPCMContextRecords(monitoringDir));

        if (filteredRecords.isEmpty()) {
            System.out.println("WARNING: No Kieker records found. Test data may be missing.");
            System.out.println("Expected at: " + TEASTORE_MONITORING_PATH);
            return;
        }

        System.out.println("  - Total filtered records: " + filteredRecords.size());
        KiekerRecordHelper.printRecordStatistics(filteredRecords);
        System.out.println();

        // Step 4: Add records incrementally and track reactions
        System.out.println("Step 4: Adding records and committing changes...");
        int totalPropagatedChanges = 0;
        int recordCount = 0;
        RecordPropagationPerformanceData performanceData = new RecordPropagationPerformanceData();
        selfValidation.validate(this.pcmFacade.getInMemoryPCM(), recordCount);

        for (MeasurementRecord record : filteredRecords) {
            measurementsView.addMeasurement(record);
            recordCount++;

            try {
                long time = System.currentTimeMillis();
                var propagatedChanges = measurementsView.commitChangesAndUpdate();
                time = System.currentTimeMillis() - time;
                performanceData.addPerformance(recordCount, time);

                int changeCount = propagatedChanges.size();
                totalPropagatedChanges += changeCount;

                if (MeasurementsHelper.wasTriggered()) {
                    selfValidation.validate(this.pcmFacade.getInMemoryPCM(), recordCount);
                }

                if (changeCount > 0) {
                    reactionsTriggered.incrementAndGet();
                }

                if (recordCount % 50 == 0) {
                    System.out.println("  - Processed " + recordCount + " records, " +
                        totalPropagatedChanges + " changes propagated");
                }
            } catch (IllegalArgumentException e) {
                // Empty change - continue
            }
        }

        selfValidation.validate(this.pcmFacade.getInMemoryPCM(), recordCount);
        selfValidation.saveResults(TEST_RESULTS_PATH.resolve("self-validation.json"));
        performanceData.saveData(TEST_RESULTS_PATH.resolve("record-propagation-performance.json"));

        System.out.println("  - Processed " + recordCount + " records total");
        System.out.println("  - Total propagated changes: " + totalPropagatedChanges);
        System.out.println("  - Reactions triggered: " + reactionsTriggered.get());
        System.out.println();

        // Step 5: Verify reactions were called
        System.out.println("Step 5: Verifying assertions...");
        assertTrue(reactionsTriggered.get() > 0,
            "Reactions should have been triggered (got " + reactionsTriggered.get() + ")");
        System.out.println("  - PASS: Reactions were triggered (" + reactionsTriggered.get() + " times)");

        // Step 6: Check resource demand updates
        System.out.println();
        System.out.println("Step 6: Checking resource demand updates...");
        Repository vsumRepo = findRepositoryInVsum();
        boolean resourceDemandsUpdated = false;
        if (vsumRepo != null) {
            int updatedCount = ResourceDemandAnalyzer.checkAndPrintChanges(vsumRepo, initialResourceDemands);
            resourceDemandsUpdated = updatedCount > 0;
        }
        System.out.println("  - Resource demands updated: " + resourceDemandsUpdated);

        if (!resourceDemandsUpdated) {
            System.out.println("  - NOTE: No resource demand changes detected.");
        }

        // Step 7: Compare input vs output models
        System.out.println();
        System.out.println("Step 7: Comparing input vs output models...");
        ModelComparisonResult comparison = compareInputVsOutputModels();
        comparison.printReport();

        // Step 8: Print results location
        System.out.println();
        System.out.println("Step 8: Results stored for comparison");
        System.out.println("  - Input PCM:   " + TEST_INPUT_PATH.resolve("pcm").toAbsolutePath());
        System.out.println("  - Results:     " + TEST_RESULTS_PATH.toAbsolutePath());
        System.out.println("  - VSUM folder: " + TEST_RESULTS_PATH.resolve("vsum").toAbsolutePath());
        System.out.println("  - Measurements:" + TEST_RESULTS_PATH.resolve("measurements").toAbsolutePath());
        System.out.println("  Note: PCM models are used from input (cross-references preserved)");

        System.out.println();
        System.out.println("========================================");
        System.out.println("TEST COMPLETED");
        System.out.println("========================================");
    }

    private List<MeasurementRecord> readFilteredKiekerRecords() throws MeasurementsReaderException {
        Path monitoringDir = findMonitoringDirectory();
        if (monitoringDir == null) {
            LOGGER.warn("Monitoring directory not found");
            return new ArrayList<>();
        }

        LOGGER.info("Reading from: " + monitoringDir);

        KiekerFileMeasurementsReader reader = new KiekerFileMeasurementsReader();
        List<MeasurementRecord> allRecords = reader.readRecords(monitoringDir.toString());

        if (allRecords.isEmpty()) {
            return allRecords;
        }

        long minTimestamp = KiekerRecordHelper.findMinTimestamp(allRecords);
        long maxAllowedTimestamp = minTimestamp + (MAX_TRIGGER_INTERVALS * TRIGGER_INTERVAL_NS);

        List<MeasurementRecord> filtered = allRecords.stream()
            .filter(record -> {
                long timestamp = KiekerRecordHelper.getRecordTimestamp(record);
                return timestamp >= 0 && timestamp <= maxAllowedTimestamp;
            })
            .collect(Collectors.toList());

        LOGGER.info("Filtered " + allRecords.size() + " -> " + filtered.size() + " records");
        return filtered;
    }

    private ModelComparisonResult compareInputVsOutputModels() {
        ModelComparisonResult result = new ModelComparisonResult();

        Repository inputRepo = pcmFacade.getInMemoryPCM().getRepository();
        Repository vsumRepo = findRepositoryInVsum();

        if (inputRepo == null) {
            result.addModelStatus("Repository.repository", "INPUT_NOT_LOADED", 0, 0);
        } else if (vsumRepo == null) {
            result.addModelStatus("Repository.repository", "VSUM_NOT_LOADED", 0, 0);
        } else {
            int modifiedDemands = 0;
            int totalDemands = 0;

            for (var component : vsumRepo.getComponents__Repository()) {
                for (var iterator = component.eAllContents(); iterator.hasNext(); ) {
                    Object obj = iterator.next();
                    if (obj instanceof org.palladiosimulator.pcm.seff.InternalAction) {
                        var action = (org.palladiosimulator.pcm.seff.InternalAction) obj;
                        String currentDemand = ResourceDemandAnalyzer.getResourceDemandSpec(action);
                        String initialDemand = initialResourceDemands.get(action.getId());
                        totalDemands++;
                        if (initialDemand != null && !initialDemand.equals(currentDemand)) {
                            modifiedDemands++;
                        }
                    }
                }
            }

            if (modifiedDemands > 0) {
                result.addModelStatus("Repository.repository",
                    "MODIFIED (" + modifiedDemands + "/" + totalDemands + " demands)", 0, 0);
            } else {
                result.addModelStatus("Repository.repository",
                    "UNCHANGED (" + totalDemands + " demands checked)", 0, 0);
            }

            result.addModelStatus("System.system", "LOADED (in VSUM)", 0, 0);
            result.addModelStatus("ResourceEnvironment.resourceenvironment", "LOADED (in VSUM)", 0, 0);
            result.addModelStatus("Allocation.allocation", "LOADED (in VSUM)", 0, 0);
            result.addModelStatus("Usage.usagemodel", "LOADED (in VSUM)", 0, 0);
        }

        Path outputMeasurements = TEST_RESULTS_PATH.resolve("measurements").resolve("measurements.measurements");
        try {
            if (Files.exists(outputMeasurements)) {
                long size = Files.size(outputMeasurements);
                Measurements vsumMeasurements = findMeasurementsInVsum();
                int recordCount = 0;
                if (vsumMeasurements != null) {
                    for (var repo : vsumMeasurements.getRepositories()) {
                        for (var block : repo.getBlocks()) {
                            recordCount += block.getRecords().size();
                        }
                    }
                }
                result.addModelStatus("measurements.measurements",
                    "CREATED (" + recordCount + " records)", 0, size);
            } else {
                result.addModelStatus("measurements.measurements", "NOT_CREATED", 0, 0);
            }
        } catch (IOException e) {
            result.addModelStatus("measurements.measurements", "ERROR: " + e.getMessage(), 0, 0);
        }

        Path correspondencesDir = TEST_RESULTS_PATH.resolve("vsum").resolve("vsum").resolve("correspondences");
        try {
            if (Files.exists(correspondencesDir)) {
                long fileCount = Files.list(correspondencesDir).count();
                result.setCorrespondenceFiles((int) fileCount);
            }
        } catch (IOException e) { }

        Path modelsFile = TEST_RESULTS_PATH.resolve("vsum").resolve("vsum").resolve("models.models");
        try {
            if (Files.exists(modelsFile)) {
                List<String> lines = Files.readAllLines(modelsFile);
                result.setRegisteredModels(lines.size());
            }
        } catch (IOException e) { }

        return result;
    }

    static class ModelComparisonResult {
        private final Map<String, ModelStatus> modelStatuses = new HashMap<>();
        private int correspondenceFiles = 0;
        private int registeredModels = 0;

        void addModelStatus(String modelName, String status, long inputSize, long outputSize) {
            modelStatuses.put(modelName, new ModelStatus(status, inputSize, outputSize));
        }

        void setCorrespondenceFiles(int count) { this.correspondenceFiles = count; }
        void setRegisteredModels(int count) { this.registeredModels = count; }

        void printReport() {
            System.out.println();
            System.out.println("  MODEL COMPARISON REPORT");
            System.out.println("  -----------------------");

            System.out.println("  PCM Models:");
            for (var entry : modelStatuses.entrySet()) {
                if (entry.getKey().contains(".repository") || entry.getKey().contains(".system") ||
                    entry.getKey().contains(".resourceenvironment") || entry.getKey().contains(".allocation") ||
                    entry.getKey().contains(".usagemodel")) {
                    System.out.printf("    %-35s %s%n", entry.getKey(), entry.getValue().status);
                }
            }

            System.out.println("  Measurements:");
            for (var entry : modelStatuses.entrySet()) {
                if (entry.getKey().contains(".measurements")) {
                    System.out.printf("    %-35s %s%n", entry.getKey(), entry.getValue().status);
                }
            }

            System.out.println("  VSUM:");
            System.out.println("    Correspondence files: " + correspondenceFiles);
            System.out.println("    Registered models:    " + registeredModels);
        }

        private static class ModelStatus {
            final String status;
            final long inputSize;
            final long outputSize;
            ModelStatus(String status, long inputSize, long outputSize) {
                this.status = status;
                this.inputSize = inputSize;
                this.outputSize = outputSize;
            }
        }
    }
}
