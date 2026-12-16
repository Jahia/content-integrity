package org.jahia.modules.contentintegrity.jcrcommands;

import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang.StringUtils;
import org.apache.karaf.shell.api.action.Action;
import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.Completion;
import org.apache.karaf.shell.api.action.Option;
import org.apache.karaf.shell.api.action.lifecycle.Reference;
import org.apache.karaf.shell.api.action.lifecycle.Service;
import org.apache.karaf.shell.api.console.Session;
import org.jahia.modules.contentintegrity.api.ContentIntegrityService;
import org.jahia.modules.contentintegrity.jcrcommands.completers.CheckIdCompleter;
import org.jahia.modules.contentintegrity.jcrcommands.completers.JCRNodeCompleter;
import org.jahia.modules.contentintegrity.services.ContentIntegrityResults;
import org.jahia.modules.contentintegrity.services.Utils;
import org.jahia.modules.contentintegrity.services.exceptions.ConcurrentExecutionException;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Command(scope = "jcr", name = "integrity-check", description = "Runs an integrity scan")
@Service
public class CheckIntegrityCommand extends JCRCommandSupport implements Action {

    @Reference
    private ContentIntegrityService integrityService;

    private static final char SKIP_MARKER = ':';
    @Reference
    private Session session;

    @Option(name = "-l", aliases = "--limit", description = "Maximum number of lines to print")
    private String limit;

    // If the root node of the scan is listed, then no node is scanned
    // if a node stored outside from the scanned subtree is listed, then excluding it has no effect
    // If a parent node of the root node of the scan is listed, then excluding it has no effect (e.g. excluding /sites when scanning from /sites/digitall will not prevent from scanning)
    @Option(name = "-x", aliases = "--exclude", multiValued = true, description = "Path(s) to exclude from the scan")
    @Completion(JCRNodeCompleter.class)
    private List<String> excludedPaths;

    @Option(name = "-c", aliases = "--checks", multiValued = true, description = "Checks to execute, specified by their ID. Only the specified checks will be executed during the current scan, no matter the global configuration. The check IDs can also be prefixed with '" + SKIP_MARKER + "' to specify a check to be skipped. In such case, the scan will execute all the currently active checks but those specified to be skipped during the current scan")
    @Completion(CheckIdCompleter.class)
    private List<String> checks;

    @Option(name = "--skipMP", description = "If specified, the virtual nodes are excluded from the scan")
    private boolean skipMP;

    @Override
    public Object execute() throws Exception {
        final String currentPath = StringUtils.defaultString(getCurrentPath(session), "/");
        final ContentIntegrityResults integrityResults;
        try {
            integrityResults = integrityService.validateIntegrity(currentPath, excludedPaths, skipMP, getCurrentWorkspace(session), getChecksToExecute(), CONSOLE);
        } catch (ConcurrentExecutionException cee) {
            System.out.println(cee.getMessage());
            return null;
        }
        printContentIntegrityErrors(integrityResults, limit, session);
        return null;
    }

    private List<String> getChecksToExecute() {
        // A blank ID, such as -c "", selects no check: the scan runs the active checks, as without -c
        final List<String> checkIDs = CollectionUtils.isEmpty(checks) ? null
                : checks.stream().map(StringUtils::trim).filter(StringUtils::isNotEmpty).collect(Collectors.toList());
        if (CollectionUtils.isEmpty(checkIDs)) return null;

        final Map<Boolean, List<String>> partition = checkIDs.stream().collect(Collectors.partitioningBy(id -> id.charAt(0) != SKIP_MARKER));
        final List<String> whiteList = partition.get(true);
        final List<String> blackList = partition.get(false).stream()
                .map(id -> id.substring(1)).filter(StringUtils::isNotBlank).collect(Collectors.toList());

        return Utils.getChecksToExecute(integrityService, whiteList, blackList, CONSOLE);
    }
}
