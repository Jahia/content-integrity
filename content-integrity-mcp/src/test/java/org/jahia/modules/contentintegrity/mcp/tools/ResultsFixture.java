package org.jahia.modules.contentintegrity.mcp.tools;

import org.jahia.modules.contentintegrity.api.ContentIntegrityError;
import org.jahia.modules.contentintegrity.api.ContentIntegrityResults;
import org.jahia.modules.contentintegrity.api.ContentIntegrityService;
import org.jahia.modules.contentintegrity.api.FixAllRunningException;
import org.jahia.modules.contentintegrity.api.FixValuesDefinition;
import org.jahia.modules.contentintegrity.api.ScanResultsDetails;
import org.jahia.modules.contentintegrity.api.ScanResultsService;

import javax.jcr.RepositoryException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Stored results with their errors, and the services which read and fix them
 */
final class ResultsFixture {

    final List<ContentIntegrityError> errors = new ArrayList<>();
    final Set<String> fixable = new HashSet<>();
    final Set<String> takesValues = new HashSet<>();
    // The errors whose node, or its translation, cannot be read to describe the values of their fix
    final Set<String> unreadableTargets = new HashSet<>();
    final Set<String> failingFixes = new HashSet<>();
    final List<String> fixedIDs = new ArrayList<>();
    final List<List<String>> fixedValues = new ArrayList<>();
    final List<String> checkIdentifiers = new ArrayList<>(List.of("1", "2"));
    boolean fixAllRunning;
    boolean scanRunning;
    long scanDate;
    ContentIntegrityResults results;

    ResultsFixture(long scanDate) {
        this.scanDate = scanDate;
    }

    ResultsFixture add(ContentIntegrityError error) {
        errors.add(error);
        return this;
    }

    ContentIntegrityResults results() {
        if (results == null) results = new ContentIntegrityResults(scanDate, 1000L, "default", errors, new ArrayList<>());
        return results;
    }

    ScanResultsDetails details() {
        final Map<String, Object> props = new HashMap<>();
        props.put("results", results());
        props.put("resultsID", results().getID());
        props.put("errors", errors);
        props.put("errorCount", errors.size());
        props.put("totalErrorCount", errors.size());
        return Fakes.bean(ScanResultsDetails.class, props, Map.of(
                "getError", args -> errors.stream().filter(e -> e.getErrorID().equals(args[0])).findFirst().orElse(null),
                "getColumnValue", args -> ((ContentIntegrityError) args[0]).isFixed() ? "fixed" : "notFixed",
                "getPossibleValues", args -> Map.of(ScanResultsDetails.CHECK_NAME, Map.of("CheckA", (long) errors.size()),
                        ScanResultsDetails.SITE, Map.of("mysite", (long) errors.size())),
                "fixErrors", args -> fix(castList(args[0]), castList(args[1]))));
    }

    @SuppressWarnings("unchecked")
    private static <T> List<T> castList(Object list) {
        return (List<T>) list;
    }

    private List<ContentIntegrityError> fix(List<String> ids, List<List<String>> values) {
        if (fixAllRunning) throw new FixAllRunningException(results().getID());
        final List<ContentIntegrityError> fixed = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            final String id = ids.get(i);
            final ContentIntegrityError error = errors.stream().filter(e -> e.getErrorID().equals(id)).findFirst().orElseThrow();
            fixedIDs.add(id);
            fixedValues.add(values.get(i));
            if (failingFixes.contains(id)) {
                error.setFixFailed(true);
                error.setFixFailureMessage("Failure of " + id);
            } else {
                error.setFixed(true);
            }
            fixed.add(error);
        }
        return fixed;
    }

    ScanResultsService resultsService() {
        return Fakes.bean(ScanResultsService.class, new HashMap<>(), Map.of(
                "getScanResultsDetails", args -> args[0] == null || args[0].equals(results().getID()) ? details() : null));
    }

    ContentIntegrityService service() {
        return Fakes.bean(ContentIntegrityService.class, new HashMap<>(), Map.of(
                "isFixable", args -> fixable.contains(((ContentIntegrityError) args[0]).getErrorID()),
                "getFixValuesDefinition", args -> {
                    final String errorID = ((ContentIntegrityError) args[0]).getErrorID();
                    if (unreadableTargets.contains(errorID)) {
                        ResultsFixture.<RuntimeException>sneakyThrow(new RepositoryException("The translation is not published anymore"));
                    }
                    return takesValues.contains(errorID) ?
                            new FixValuesDefinition("principal", "String", false, List.of("alice", "bob"), List.of(), List.of()) : null;
                },
                "getContentIntegrityChecksIdentifiers", args -> checkIdentifiers,
                "isScanRunning", args -> scanRunning));
    }

    // The fake throws the checked exception that ContentIntegrityService.getFixValuesDefinition declares
    @SuppressWarnings("unchecked")
    private static <E extends Throwable> void sneakyThrow(Throwable e) throws E {
        throw (E) e;
    }
}
