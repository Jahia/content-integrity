package org.jahia.modules.contentintegrity.services;

import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang.StringUtils;
import org.apache.commons.lang.WordUtils;
import org.jahia.bin.filters.jcr.JcrSessionFilter;
import org.jahia.modules.contentintegrity.api.ConcurrentExecutionException;
import org.jahia.modules.contentintegrity.api.Constants;
import org.jahia.modules.contentintegrity.api.ContentIntegrityReport;
import org.jahia.modules.contentintegrity.api.ContentIntegrityResults;
import org.jahia.modules.contentintegrity.api.ContentIntegrityService;
import org.jahia.modules.contentintegrity.api.ExternalLogger;
import org.jahia.modules.contentintegrity.api.ScanExecution;
import org.jahia.modules.contentintegrity.api.ScanExecutionService;
import org.jahia.services.content.JCRSessionFactory;
import org.jahia.services.usermanager.JahiaUser;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

@Component(service = ScanExecutionService.class, immediate = true)
public class ScanExecutionServiceImpl implements ScanExecutionService {

    private static final Logger logger = LoggerFactory.getLogger(ScanExecutionServiceImpl.class);

    public static final String ABBREVIATED_LINE_SUFFIX = " [...]";
    public static final String NO_CHECK_SELECTED = "No check selected";
    public static final String NO_ERROR_FOUND = "No error found";

    // The executions, the oldest first. Written by the thread of each scan, read by the clients which follow them
    private final Map<String, Execution> executions = Collections.synchronizedMap(new LinkedHashMap<>());

    @Reference
    private ContentIntegrityService service;

    private static final class Execution {
        private final String id;
        private final Instant startDate = Instant.now();
        private final List<String> log = Collections.synchronizedList(new ArrayList<>());
        private final AtomicBoolean stopRequested = new AtomicBoolean();
        private volatile ScanExecution.Status status = ScanExecution.Status.RUNNING;
        private volatile String resultsID;
        private final AtomicReference<List<ContentIntegrityReport>> reports = new AtomicReference<>();

        private Execution(String id) {
            this.id = id;
        }

        private ScanExecution snapshot() {
            // The status first: the scan writes its last lines and its outcome before its final status
            final ScanExecution.Status currentStatus = status;
            return new ScanExecution(id, currentStatus, startDate, resultsID, reports.get(), log);
        }
    }

    @Override
    public String startScan(List<String> workspaces, String path, List<String> excludedPaths, boolean skipMountPoints, List<String> checksToRun) {
        if (CollectionUtils.isEmpty(workspaces)) throw new IllegalArgumentException("No workspace to scan");

        final Execution execution = new Execution(UUID.randomUUID().toString());
        executions.put(execution.id, execution);
        final List<String> output = execution.log;
        final ScanLogger console = e -> output.add(WordUtils.abbreviate(e, 200, 250, ABBREVIATED_LINE_SUFFIX));

        if (CollectionUtils.isEmpty(checksToRun)) {
            output.add(NO_CHECK_SELECTED);
            execution.status = ScanExecution.Status.FINISHED;
            return execution.id;
        }

        // A single scan runs at a time: a scan started while another one runs fails, and has no report
        if (service.isScanRunning()) {
            output.add(new ConcurrentExecutionException().getMessage());
            execution.status = ScanExecution.Status.FAILED;
            return execution.id;
        }

        final String scannedPath = Optional.ofNullable(path).orElse(Constants.ROOT_NODE_PATH);
        final String scannedWorkspace = workspaces.size() == 1 ? workspaces.get(0) : Utils.ALL_WORKSPACES;
        final long testDate = execution.startDate.toEpochMilli();
        // The report of the scan is stored from its start, then updated with its log until its end
        final ScanReportLogger reportLogger = new ScanReportLogger(console, new ContentIntegrityResults(testDate, 0L, scannedWorkspace, new ArrayList<>(), new ArrayList<>())
                .setScannedPath(scannedPath)
                .setStatus(ContentIntegrityResults.Status.RUNNING));
        reportLogger.flush();
        execution.resultsID = reportLogger.getReport().getID();

        final JCRSessionFactory sessionFactory = JCRSessionFactory.getInstance();
        final JahiaUser currentUser = sessionFactory.getCurrentUser();
        final ExecutorService executor = Executors.newSingleThreadExecutor();
        executor.execute(() -> {
            Thread.currentThread().setPriority(Thread.MIN_PRIORITY);

            sessionFactory.setCurrentUser(currentUser);
            boolean isOver = false;
            try {
                final List<String> checksToExecute = Utils.getChecksToExecute(service, checksToRun, null, reportLogger);
                final List<ContentIntegrityResults> results = new ArrayList<>(workspaces.size());
                for (String ws : workspaces) {
                    if (execution.stopRequested.get()) break;
                    // The results of the workspaces are stored once merged
                    final ContentIntegrityResults contentIntegrityResults = service.validateIntegrity(scannedPath, excludedPaths, skipMountPoints, ws,
                            checksToExecute, reportLogger, false);
                    if (contentIntegrityResults != null)
                        results.add(contentIntegrityResults);
                }
                final boolean isStopped = execution.stopRequested.get();
                if (results.isEmpty() && !isStopped) {
                    // No workspace could be scanned: its log tells why
                    return;
                }

                final ContentIntegrityResults mergedResults = Utils.mergeResults(results, testDate, scannedWorkspace);
                // Stopped between two workspaces, or before the first one, the scan has not covered them all
                if (isStopped) mergedResults.setInterrupted(true);
                final boolean interrupted = mergedResults.isInterrupted();
                if (CollectionUtils.isEmpty(mergedResults.getErrors())) {
                    // An interrupted scan has not checked all the content: finding no error proves nothing
                    if (!interrupted) reportLogger.logLine(NO_ERROR_FOUND);
                } else {
                    final int nbErrors = mergedResults.getErrors().size();
                    final String details = workspaces.size() == 1 ?
                            StringUtils.EMPTY :
                            results.stream()
                                    .map(r -> r.getWorkspace() + " : " + r.getErrors().size())
                                    .collect(Collectors.joining(" , ", " [", "]"));

                    reportLogger.logLine(String.format("%d error%s found%s", nbErrors, nbErrors == 1 ? StringUtils.EMPTY : "s", details));

                    if (Utils.writeDumpInTheJCR(mergedResults, false, reportLogger)) {
                        execution.reports.set(mergedResults.getReports());
                    }
                }
                // The results are stored before the status changes, so that a client which reads it finds them
                service.saveResults(mergedResults, reportLogger.getLines(), true);
                isOver = true;
                execution.status = interrupted ? ScanExecution.Status.INTERRUPTED : ScanExecution.Status.FINISHED;
            } catch (ConcurrentExecutionException cee) {
                logger.error("", cee);
                reportLogger.logLine(cee.getMessage());
            } catch (RuntimeException e) {
                logger.error("The scan {} failed", execution.id, e);
                reportLogger.logLine(String.format("The scan failed: %s", e.getMessage()));
            } finally {
                if (!isOver) {
                    reportLogger.getReport().setStatus(ContentIntegrityResults.Status.FAILED);
                    service.saveResults(reportLogger.getReport(), reportLogger.getLines(), false);
                    execution.status = ScanExecution.Status.FAILED;
                }
                JcrSessionFilter.endRequest();
            }
        });
        // The thread ends with its task: an executor never shut down keeps its idle thread until the server stops
        executor.shutdown();
        return execution.id;
    }

    @Override
    public ScanExecution getExecution(String executionID) {
        if (StringUtils.isBlank(executionID)) return null;
        return Optional.ofNullable(executions.get(executionID)).map(Execution::snapshot).orElse(null);
    }

    @Override
    public String getLatestExecutionID() {
        synchronized (executions) {
            String latest = null;
            String latestRunning = null;
            for (Execution execution : executions.values()) {
                latest = execution.id;
                if (execution.status == ScanExecution.Status.RUNNING) latestRunning = execution.id;
            }
            return latestRunning != null ? latestRunning : latest;
        }
    }

    @Override
    public boolean stopScan(String executionID) {
        final Execution execution = StringUtils.isBlank(executionID) ? null : executions.get(executionID);
        // Only this execution can be stopped: the scan which runs may have been started by another one.
        // Its status becomes INTERRUPTED once its scan has ended, so that no other scan is started in between.
        if (execution == null || execution.status != ScanExecution.Status.RUNNING || !execution.stopRequested.compareAndSet(false, true)) {
            return false;
        }

        // Between two workspaces, no tree is being scanned: the scan stops before the next workspace
        if (service.isScanRunning()) service.stopRunningScan();
        return true;
    }

    private interface ScanLogger extends ExternalLogger {
        @Override
        default boolean includeSummary() {
            return true;
        }
    }
}
