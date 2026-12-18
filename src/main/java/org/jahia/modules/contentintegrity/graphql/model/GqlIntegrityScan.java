package org.jahia.modules.contentintegrity.graphql.model;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import io.reactivex.Flowable;
import org.apache.commons.lang.StringUtils;
import org.jahia.modules.contentintegrity.api.ScanExecution;
import org.jahia.modules.contentintegrity.api.ScanExecutionService;
import org.jahia.osgi.BundleUtils;
import org.reactivestreams.Publisher;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * An execution of a scan, run by the {@link ScanExecutionService}
 */
public class GqlIntegrityScan {

    private static final int LOGS_LIMIT_CLIENT_SIDE_INTRO_SIZE = 100;
    private static final int LOGS_LIMIT_CLIENT_SIDE_END_SIZE = 500;
    private static final int LOGS_LIMIT_CLIENT_SIDE_TOTAL_SIZE = LOGS_LIMIT_CLIENT_SIDE_INTRO_SIZE + LOGS_LIMIT_CLIENT_SIDE_END_SIZE + 1;
    private static final String UNKNOWN_EXECUTION = "Unknown execution ID";
    private static final long PROGRESS_INTERVAL_MS = 1000L;

    private final ScanExecutionService executionService;
    private String id;

    public GqlIntegrityScan(ScanExecutionService executionService, String executionID) {
        this.executionService = executionService;
        id = StringUtils.isNotBlank(executionID) ? executionID : executionService.getLatestExecutionID();
    }

    public String startScan(GqlIntegrityService.Workspace workspace, String path, List<String> excludedPaths, Boolean skipMountPoints, List<String> checksToRun) {
        // Boxed: graphql-java 13 (Jahia 8.1) passes null for a declared variable left unset, instead of the default value
        id = executionService.startScan(workspace.getWorkspaces(), path, excludedPaths, Boolean.TRUE.equals(skipMountPoints), checksToRun);
        return id;
    }

    private Optional<ScanExecution> getExecution() {
        return Optional.ofNullable(executionService.getExecution(id));
    }

    @GraphQLField
    @GraphQLName("logs")
    public List<String> getExecutionLogs() {
        return getExecution()
                .map(execution -> limitLogs(execution.getLogs()))
                .orElseGet(() -> Collections.singletonList(UNKNOWN_EXECUTION));
    }

    private static List<String> limitLogs(List<String> logs) {
        final int size = logs.size();
        if (size < LOGS_LIMIT_CLIENT_SIDE_TOTAL_SIZE) return logs;

        final Stream<String> limitMsg = Stream.of(StringUtils.EMPTY, String.format("Limit reached. Displaying the last %d lines", LOGS_LIMIT_CLIENT_SIDE_END_SIZE), StringUtils.EMPTY);
        final Stream<String> logsBeginning = Stream.concat(logs.stream().limit(LOGS_LIMIT_CLIENT_SIDE_INTRO_SIZE), limitMsg);
        return Stream.concat(logsBeginning, logs.stream().skip((long) size - LOGS_LIMIT_CLIENT_SIDE_END_SIZE)).collect(Collectors.toList());
    }

    // The lines written since the previous event: beyond the limit, only the last ones are sent
    private static List<String> limitNewLogs(List<String> lines) {
        final int size = lines.size();
        if (size <= LOGS_LIMIT_CLIENT_SIDE_END_SIZE) return lines;

        final List<String> limited = new ArrayList<>(LOGS_LIMIT_CLIENT_SIDE_END_SIZE + 1);
        limited.add(String.format("[%d lines skipped]", size - LOGS_LIMIT_CLIENT_SIDE_END_SIZE));
        limited.addAll(lines.subList(size - LOGS_LIMIT_CLIENT_SIDE_END_SIZE, size));
        return limited;
    }

    /**
     * Follows an execution: an event when it has written new log lines, at most every second, then a last one once it
     * is over. The first event carries the lines written so far, so that a client which subscribes to a running scan
     * receives all its logs, once each.
     */
    public static Publisher<GqlIntegrityScanProgress> follow(String executionID) {
        return Flowable.defer(() -> {
            final ScanExecutionService executionService = BundleUtils.getOsgiService(ScanExecutionService.class, null);
            // The number of lines already sent to this subscriber, -1 before its first event
            final int[] sentLines = {-1};
            return Flowable.interval(0L, PROGRESS_INTERVAL_MS, TimeUnit.MILLISECONDS)
                    .concatMap(tick -> {
                        final GqlIntegrityScanProgress progress = readProgress(executionService, executionID, sentLines);
                        return progress == null ? Flowable.<GqlIntegrityScanProgress>empty() : Flowable.just(progress);
                    })
                    .takeUntil(progress -> !ScanExecution.Status.RUNNING.getDescription().equals(progress.getStatus()));
        });
    }

    private static GqlIntegrityScanProgress readProgress(ScanExecutionService executionService, String executionID, int[] sentLines) {
        // The status is read before the log: the scan writes its last lines before its final status, so none can be missed
        final ScanExecution execution = executionService.getExecution(executionID);
        final boolean isRunning = execution != null && execution.isRunning();
        final List<String> logs = execution == null ? Collections.emptyList() : execution.getLogs();
        final boolean isFirst = sentLines[0] < 0;
        final List<String> newLines = isFirst ? limitLogs(logs) : limitNewLogs(logs.subList(Math.min(sentLines[0], logs.size()), logs.size()));
        sentLines[0] = logs.size();
        if (!isFirst && newLines.isEmpty() && isRunning) return null;

        if (execution == null) return new GqlIntegrityScanProgress(executionID, UNKNOWN_EXECUTION, null, null, new ArrayList<>(newLines));
        return new GqlIntegrityScanProgress(executionID, execution.getStatus().getDescription(), execution.getStartDate().toString(),
                execution.getResultsID(), new ArrayList<>(newLines));
    }

    @GraphQLField
    @GraphQLName("status")
    public String getExecutionStatus() {
        return getExecution().map(execution -> execution.getStatus().getDescription()).orElse(UNKNOWN_EXECUTION);
    }

    @GraphQLField
    @GraphQLName("id")
    public String getID() {
        return id;
    }

    @GraphQLField
    @GraphQLName("startDate")
    @GraphQLDescription("Date at which the scan was started, in the ISO-8601 format")
    public String getStartDate() {
        return getExecution().map(execution -> execution.getStartDate().toString()).orElse(null);
    }

    @GraphQLField
    @GraphQLName("reports")
    public List<GqlScanReportFile> getReports() {
        return getExecution()
                .map(ScanExecution::getReports)
                .map(reports -> reports.stream().map(GqlScanReportFile::new).collect(Collectors.toList()))
                .orElse(null);
    }

    @GraphQLField
    @GraphQLName("resultsID")
    @GraphQLDescription("The identifier of the results of the scan, which are stored from its start")
    public String getResultsIdentifier() {
        return getExecution().map(ScanExecution::getResultsID).orElse(null);
    }

    public boolean stopRunningScan() {
        return executionService.stopScan(id);
    }
}
