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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import org.apache.log4j.Logger;

import cipm.consistency.bridge.monitoring.records.PCMContextRecord;
import cipm.consistency.measurements.InternalActionRecord;
import cipm.consistency.measurements.MeasurementRecord;
import cipm.consistency.measurements.ServiceContextRecord;
import cipm.consistency.measurements.reader.MeasurementsReaderException;
import cipm.consistency.measurements.reader.kieker.KiekerFileMeasurementsReader;

/**
 * Shared utility methods for reading and processing Kieker monitoring records.
 *
 * @author Manar Mazkatli
 */
public final class KiekerRecordHelper {

    private static final Logger LOGGER = Logger.getLogger(KiekerRecordHelper.class);

    private KiekerRecordHelper() { }

    public static List<MeasurementRecord> readAllMeasurementRecords(Path monitoringDir)
            throws MeasurementsReaderException {
        if (monitoringDir == null) {
            return new ArrayList<>();
        }

        System.out.println("Reading Kieker records from: " + monitoringDir);
        KiekerFileMeasurementsReader reader = new KiekerFileMeasurementsReader();
        List<MeasurementRecord> records = reader.readRecords(monitoringDir.toString());
        System.out.println("Total records read: " + records.size());

        printRecordStatistics(records);
        return records;
    }

    public static List<PCMContextRecord> readAllPCMContextRecords(Path monitoringDir)
            throws MeasurementsReaderException {
        return new KiekerFileMeasurementsReader()
            .readKiekerRecords(monitoringDir.toString())
            .stream()
            .filter(PCMContextRecord.class::isInstance)
            .map(PCMContextRecord.class::cast)
            .collect(Collectors.toList());
    }

    public static void printRecordStatistics(List<MeasurementRecord> records) {
        int internal = 0, service = 0, loop = 0, branch = 0, resource = 0, other = 0;
        for (MeasurementRecord r : records) {
            if (r instanceof InternalActionRecord) internal++;
            else if (r instanceof ServiceContextRecord) service++;
            else if (r instanceof cipm.consistency.measurements.LoopActionRecord) loop++;
            else if (r instanceof cipm.consistency.measurements.BranchActionRecord) branch++;
            else if (r instanceof cipm.consistency.measurements.ResourceUtilizationRecord) resource++;
            else other++;
        }
        System.out.println("  InternalAction: " + internal + ", Service: " + service
            + ", Loop: " + loop + ", Branch: " + branch
            + ", Resource: " + resource + ", Other: " + other);
    }

    public static List<List<MeasurementRecord>> splitIntoBlocks(
            List<MeasurementRecord> records, long blockDurationNs) {
        if (records.isEmpty()) {
            return new ArrayList<>();
        }

        long minTimestamp = findMinTimestamp(records);

        List<List<MeasurementRecord>> blocks = new ArrayList<>();
        List<MeasurementRecord> currentBlock = new ArrayList<>();
        long currentBlockEnd = minTimestamp + blockDurationNs;

        for (MeasurementRecord record : records) {
            long ts = getRecordTimestamp(record);

            if (ts <= 0) {
                currentBlock.add(record);
                continue;
            }

            while (ts > currentBlockEnd) {
                if (!currentBlock.isEmpty()) {
                    blocks.add(currentBlock);
                    currentBlock = new ArrayList<>();
                }
                currentBlockEnd += blockDurationNs;
            }

            currentBlock.add(record);
        }

        if (!currentBlock.isEmpty()) {
            blocks.add(currentBlock);
        }

        return blocks;
    }

    public static long getRecordTimestamp(MeasurementRecord record) {
        if (record instanceof ServiceContextRecord) {
            return ((ServiceContextRecord) record).getEntryTime();
        } else if (record instanceof InternalActionRecord) {
            return ((InternalActionRecord) record).getEntryTime();
        }
        return -1;
    }

    public static long findMinTimestamp(List<MeasurementRecord> records) {
        long min = Long.MAX_VALUE;
        for (MeasurementRecord record : records) {
            long ts = getRecordTimestamp(record);
            if (ts > 0 && ts < min) {
                min = ts;
            }
        }
        return min;
    }

    public static Path findMonitoringDirectory(String monitoringPath) {
        String[] basePaths = {
            System.getProperty("user.dir"),
            System.getProperty("user.dir") + "/..",
            ".", ".."
        };
        for (String basePath : basePaths) {
            Path dir = Path.of(basePath, monitoringPath);
            if (Files.exists(dir) && Files.isDirectory(dir)) {
                return dir;
            }
        }
        LOGGER.warn("Monitoring directory not found: " + monitoringPath);
        return null;
    }
}
