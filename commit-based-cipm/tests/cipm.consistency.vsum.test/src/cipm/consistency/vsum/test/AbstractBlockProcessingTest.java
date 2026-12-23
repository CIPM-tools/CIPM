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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.palladiosimulator.pcm.repository.Repository;

import cipm.consistency.bridge.monitoring.records.PCMContextRecord;
import com.fasterxml.jackson.databind.json.JsonMapper;

import cipm.consistency.cpr.measurementshelper.MeasurementsHelper;
import cipm.consistency.cpr.measurementshelper.ValidationHelper;
import cipm.consistency.cpr.measurementshelper.validation.InMemoryMonitoringDataSource;
import cipm.consistency.cpr.measurementshelper.validation.ResourceDemandValidator;
import cipm.consistency.measurements.InternalActionRecord;
import cipm.consistency.measurements.MeasurementRecord;
import cipm.consistency.measurements.reader.MeasurementsReaderException;
import cipm.consistency.vsum.test.validation.SelfValidationExecutor;
import tools.cipm.views.measurements.CipmMeasurementsViewType;
import tools.cipm.views.measurements.MeasurementsView;

/**
 * Abstract base for block-processing calibration strategy tests.
 *
 * <p>Provides the common block-processing test flow:
 * read records, split into blocks, process each block (add/commit/persist/clear),
 * then verify results. Subclasses configure their calibration strategy
 * and provide strategy-specific output via template methods.</p>
 *
 * @author Manar Mazkatli
 */
public abstract class AbstractBlockProcessingTest extends AbstractVsumIntegrationTest {

    /** Block duration in nanoseconds (15 seconds per block). */
    protected static final long BLOCK_DURATION_NS = 15_000_000_000L;

    @Override
    protected boolean hasBlocksOutput() { return true; }

    @Override
    protected boolean shouldCaptureInitialResourceDemands() { return true; }

    // --- Template methods for subclass customization ---

    protected abstract String getTestTitle();

    protected String getStrategyDescription() { return ""; }

    /** Print strategy-specific results after all blocks are processed. */
    protected void printStrategyResults() { }

    /** Print strategy-specific status after each block. */
    protected void printBlockStatus(int blockIdx) { }

    /** Additional verification after the main test flow. */
    protected void additionalVerification() { }

    /**
     * System property enabling the comparative self-validation of resource demand updates in the
     * Reactions ({@code -Dcipm.validation.resourceDemand=true}). Requires the headless PCM simulator.
     */
    protected static final String RESOURCE_DEMAND_VALIDATION_PROPERTY = "cipm.validation.resourceDemand";

    /** @return whether resource demand updates are validated before they are applied */
    protected boolean isResourceDemandValidationEnabled() {
        return Boolean.getBoolean(RESOURCE_DEMAND_VALIDATION_PROPERTY);
    }

    /**
     * Enables the comparative self-validation for the Reactions, validating against the monitoring
     * records of this test (each validation only uses the records up to its validation time point).
     *
     * @return the validator, or {@code null} if disabled
     */
    private ResourceDemandValidator configureResourceDemandValidation(List<PCMContextRecord> records) {
        if (!isResourceDemandValidationEnabled()) {
            return null;
        }
        ResourceDemandValidator validator = new ResourceDemandValidator(new ValidationHelper(),
            new InMemoryMonitoringDataSource(records));
        MeasurementsHelper.setResourceDemandValidator(validator);
        System.out.println("Comparative self-validation of resource demand updates ENABLED");
        return validator;
    }

    @Test
    public void testBlockProcessing() throws Exception {
        System.out.println("========================================");
        System.out.println(getTestTitle());
        System.out.println("========================================");
        if (!getStrategyDescription().isEmpty()) {
            System.out.println(getStrategyDescription());
        }
        System.out.println();

        // Step 1: Read all Kieker records
        Path monitoringDir = findMonitoringDirectory();
        List<MeasurementRecord> allRecords = KiekerRecordHelper.readAllMeasurementRecords(monitoringDir);
        if (allRecords.isEmpty()) {
            System.out.println("WARNING: No Kieker records found. Skipping test.");
            return;
        }
        List<PCMContextRecord> pcmContextRecords = KiekerRecordHelper.readAllPCMContextRecords(monitoringDir);
        SelfValidationExecutor selfValidation = new SelfValidationExecutor(pcmContextRecords);
        ResourceDemandValidator resourceDemandValidator = configureResourceDemandValidation(pcmContextRecords);

        long internalCount = allRecords.stream()
            .filter(r -> r instanceof InternalActionRecord).count();
        System.out.println("InternalActionRecords: " + internalCount);
        System.out.println();

        // Step 2: Split into time-based blocks
        List<List<MeasurementRecord>> blocks = KiekerRecordHelper.splitIntoBlocks(
            allRecords, BLOCK_DURATION_NS);
        System.out.println("Split into " + blocks.size() + " blocks ("
            + (BLOCK_DURATION_NS / 1_000_000_000L) + "s each)");
        System.out.println();
        allRecords = null;

        // Step 3: Create MeasurementsView
        CipmMeasurementsViewType viewType = new CipmMeasurementsViewType("MeasurementsView");
        var viewSelector = viewType.createSelector(vsumFacade.getVsum());
        MeasurementsView measurementsView = viewType.createView(viewSelector);
        assertNotNull(measurementsView, "MeasurementsView should be created");

        // Step 4: Process each block
        int totalPropagatedChanges = 0;
        int totalRecordsProcessed = 0;
        int totalInternalActions = 0;
        RecordPropagationPerformanceData performanceData = new RecordPropagationPerformanceData();
        selfValidation.validate(this.pcmFacade.getInMemoryPCM(), 0);

        for (int blockIdx = 0; blockIdx < blocks.size(); blockIdx++) {
            List<MeasurementRecord> blockRecords = blocks.get(blockIdx);
            long blockStart = System.currentTimeMillis();

            int blockInternalCount = (int) blockRecords.stream()
                .filter(r -> r instanceof InternalActionRecord).count();

            System.out.println("--- Block " + (blockIdx + 1) + "/" + blocks.size()
                + " (" + blockRecords.size() + " records, "
                + blockInternalCount + " internal actions) ---");

            // 4a: Add each record and commit individually
            int blockChanges = 0;
            for (int i = 0; i < blockRecords.size(); i++) {
                measurementsView.addMeasurement(blockRecords.get(i));

                try {
                    long time = System.currentTimeMillis();
                    var propagatedChanges = measurementsView.commitChangesAndUpdate();
                    time = System.currentTimeMillis() - time;

                    performanceData.addPerformance(totalRecordsProcessed + i, time);
                    blockChanges += propagatedChanges.size();

                    if (MeasurementsHelper.wasTriggered()) {
                        selfValidation.validate(this.pcmFacade.getInMemoryPCM(),
                            totalRecordsProcessed + i);
                    }
                } catch (IllegalArgumentException e) {
                    // Empty change
                }

                if ((i + 1) % 100 == 0) {
                    System.out.println("  " + (i + 1) + "/" + blockRecords.size() + " records...");
                }
            }

            totalPropagatedChanges += blockChanges;
            totalRecordsProcessed += blockRecords.size();
            totalInternalActions += blockInternalCount;

            // 4b: Persist block to disk
            BlockPersistenceManager.persistBlockFromView(blockIdx, measurementsView,
                getBlocksOutputPath());

            // 4c: Clear records from VSUM memory
            int cleared = measurementsView.clearCurrentBlock();
            try { measurementsView.commitChangesAndUpdate(); }
            catch (IllegalArgumentException e) { }

            // 4d: Start a new block for the next interval
            if (blockIdx < blocks.size() - 1) {
                measurementsView.startNewBlock();
                try { measurementsView.commitChangesAndUpdate(); }
                catch (IllegalArgumentException e) { }
            }

            long blockDuration = System.currentTimeMillis() - blockStart;
            System.out.println("  Changes: " + blockChanges + ", Cleared: " + cleared
                + ", Duration: " + blockDuration + "ms");

            printBlockStatus(blockIdx);
            System.out.println();

            blocks.set(blockIdx, null);
        }

        // Step 5: Save validation and performance data
        selfValidation.validate(this.pcmFacade.getInMemoryPCM(), totalRecordsProcessed);
        selfValidation.saveResults(getTestResultsPath().resolve("self-validation.json"));
        performanceData.saveData(getTestResultsPath().resolve("record-propagation-performance.json"));
        if (resourceDemandValidator != null) {
            new JsonMapper().writeValue(
                getTestResultsPath().resolve("resource-demand-validation.json").toFile(),
                resourceDemandValidator.getHistory());
        }

        // Step 6: Print results
        System.out.println("========================================");
        System.out.println("RESULTS");
        System.out.println("========================================");
        System.out.println("Total records processed: " + totalRecordsProcessed);
        System.out.println("Total InternalActionRecords: " + totalInternalActions);
        System.out.println("Total propagated changes: " + totalPropagatedChanges);
        System.out.println();

        printStrategyResults();

        // Step 7: Check resource demand updates
        System.out.println();
        System.out.println("--- Resource Demand Changes (VSUM vs Initial) ---");
        Repository vsumRepo = findRepositoryInVsum();
        int updatedCount = ResourceDemandAnalyzer.checkAndPrintChanges(vsumRepo, initialResourceDemands);
        System.out.println("InternalActions updated: " + updatedCount
            + " / " + initialResourceDemands.size());

        // Step 8: Export VSUM PCM
        if (vsumRepo != null) {
            ResourceDemandAnalyzer.exportPcmToResults(vsumRepo, getTestResultsPath());
            System.out.println("VSUM PCM exported to: "
                + getTestResultsPath().resolve("pcm").toAbsolutePath());
        }

        // Step 9: Verify block files
        long blockFileCount = Files.list(getBlocksOutputPath())
            .filter(p -> p.toString().endsWith(".measurements"))
            .count();
        System.out.println();
        System.out.println("Block files on disk: " + blockFileCount);
        System.out.println("Block files path: " + getBlocksOutputPath().toAbsolutePath());
        assertTrue(blockFileCount > 0, "Block files should be persisted to disk");

        // Step 10: Replace with proxies and export
        BlockPersistenceManager.replaceVsumBlocksWithProxies(
            blocks.size(), findMeasurementsInVsum(), getBlocksOutputPath());
        BlockPersistenceManager.exportVsumMeasurementsToResults(
            findMeasurementsInVsum(), getTestResultsPath());

        additionalVerification();

        System.out.println();
        System.out.println("========================================");
        System.out.println("TEST COMPLETED");
        System.out.println("========================================");
    }
}
