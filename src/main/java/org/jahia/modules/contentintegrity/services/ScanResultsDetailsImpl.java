package org.jahia.modules.contentintegrity.services;

import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang.StringUtils;
import org.jahia.modules.contentintegrity.api.ContentIntegrityCheck;
import org.jahia.modules.contentintegrity.api.ContentIntegrityError;
import org.jahia.modules.contentintegrity.api.ContentIntegrityErrorType;
import org.jahia.modules.contentintegrity.api.ContentIntegrityResults;
import org.jahia.modules.contentintegrity.api.ContentIntegrityService;
import org.jahia.modules.contentintegrity.api.FixAllOutcome;
import org.jahia.modules.contentintegrity.api.FixSkipReason;
import org.jahia.modules.contentintegrity.api.ScanResultsDetails;
import org.jahia.modules.contentintegrity.services.checks.PublicationSanityLiveCheck;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.jcr.RepositoryException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

class ScanResultsDetailsImpl implements ScanResultsDetails {

    private static final Logger logger = LoggerFactory.getLogger(ScanResultsDetailsImpl.class);

    private final ContentIntegrityService service;
    private final ScanResultsServiceImpl resultsService;
    private final ContentIntegrityResults results;
    private final List<ContentIntegrityError> allErrors;
    private final List<ContentIntegrityError> filteredErrors;
    private final Collection<String> filters;

    ScanResultsDetailsImpl(ContentIntegrityService service, ScanResultsServiceImpl resultsService, ContentIntegrityResults results, Collection<String> filters) {
        this.service = service;
        this.resultsService = resultsService;
        this.results = results;
        this.filters = filters;
        allErrors = results.getErrors();
        filteredErrors = sortByNode(getFilteredErrors(null));
    }

    /*
     * The errors of a node are listed together, by workspace then by path, in the order of the scan: a node is saved only
     * once all its errors which can block each other are fixed, such as two missing mandatory properties.
     */
    private static List<ContentIntegrityError> sortByNode(List<ContentIntegrityError> errors) {
        final List<ContentIntegrityError> sorted = new ArrayList<>(errors);
        sorted.sort(Comparator.comparing(ContentIntegrityError::getWorkspace, Comparator.nullsFirst(Comparator.<String>naturalOrder()))
                .thenComparing(ContentIntegrityError::getPath, Comparator.nullsFirst(ScanResultsDetailsImpl::comparePaths)));
        return sorted;
    }

    /*
     * The paths are compared name by name, whatever their case, then with their case: the subtree of a node follows it, its
     * child nodes sorted as a tree displays them. Compared as strings, /a/b-c would come before /a/b/c, and every name in
     * upper case before the ones in lower case.
     */
    static int comparePaths(String a, String b) {
        final String[] namesA = StringUtils.split(a, '/');
        final String[] namesB = StringUtils.split(b, '/');
        for (int i = 0; i < Math.min(namesA.length, namesB.length); i++) {
            int compared = String.CASE_INSENSITIVE_ORDER.compare(namesA[i], namesB[i]);
            if (compared == 0) compared = namesA[i].compareTo(namesB[i]);
            if (compared != 0) return compared;
        }
        return Integer.compare(namesA.length, namesB.length);
    }

    private List<ContentIntegrityError> getFilteredErrors(Collection<String> ignoredFilters) {
        if (CollectionUtils.isEmpty(filters)) return allErrors;

        final Map<String, Set<String>> filtersMap = parseFilters(filters, ignoredFilters);

        return allErrors.stream()
                .filter(error ->
                        filtersMap.entrySet().stream().allMatch(filter -> filter.getValue().contains(columnValue(error, filter.getKey())))
                )
                .collect(Collectors.toList());
    }

    /**
     * Groups the filters, each written {@code column;value}, by column. An error matches the filters when the value of each
     * filtered column is one of the values given for that column. {@code column;} keeps the empty value.
     */
    static Map<String, Set<String>> parseFilters(Collection<String> filters, Collection<String> ignoredColumns) {
        return CollectionUtils.emptyIfNull(filters).stream()
                .filter(Objects::nonNull)
                .map(f -> StringUtils.splitPreserveAllTokens(f, ";", 2))
                .filter(f -> f.length == 2 && StringUtils.isNotEmpty(f[0]))
                .filter(f -> ignoredColumns == null || !ignoredColumns.contains(f[0]))
                .collect(Collectors.groupingBy(f -> f[0], LinkedHashMap::new,
                        Collectors.mapping(f -> f[1], Collectors.toCollection(LinkedHashSet::new))));
    }

    @Override
    public ContentIntegrityResults getResults() {
        return results;
    }

    @Override
    public String getResultsID() {
        return results.getID();
    }

    @Override
    public List<ContentIntegrityError> getErrors() {
        return Collections.unmodifiableList(filteredErrors);
    }

    @Override
    public int getErrorCount() {
        return filteredErrors.size();
    }

    @Override
    public int getTotalErrorCount() {
        return allErrors.size();
    }

    @Override
    public ContentIntegrityError getError(String errorID) {
        return filteredErrors.stream()
                .filter(e -> StringUtils.equals(e.getErrorID(), errorID))
                .findFirst().orElse(null);
    }

    private ContentIntegrityError findError(String errorID) {
        return allErrors.stream()
                .filter(e -> StringUtils.equals(e.getErrorID(), errorID))
                .findFirst().orElse(null);
    }

    @Override
    public List<ContentIntegrityError> getNodeErrors(String workspace, String path) {
        return allErrors.stream()
                .filter(e -> StringUtils.equals(e.getWorkspace(), workspace) && StringUtils.equals(e.getPath(), path))
                .collect(Collectors.toList());
    }

    @Override
    public String getColumnValue(ContentIntegrityError error, String column) {
        return columnValue(error, column);
    }

    /**
     * The value of a column of an error, offered and filtered as it is. A missing value is the empty value, as the UI tells it.
     */
    static String columnValue(ContentIntegrityError error, String column) {
        return StringUtils.defaultString(readColumnValue(error, column));
    }

    private static String readColumnValue(ContentIntegrityError error, String column) {
        switch (column) {
            case CHECK_NAME:
                return error.getIntegrityCheckName();
            case ERROR_TYPE:
                return Optional.ofNullable(error.getErrorType()).map(ContentIntegrityErrorType::getKey).orElse(StringUtils.EMPTY);
            case WORKSPACE:
                return error.getWorkspace();
            case SITE:
                return error.getSite();
            case NODE_PRIMARY_TYPE:
                return error.getPrimaryType();
            case LOCALE:
                return error.getLocale();
            case MESSAGE:
                return error.getConstraintMessage();
            case IMPORT_ERROR:
                return Optional.ofNullable(error.getErrorType()).map(ContentIntegrityErrorType::isBlockingImport).orElse(Boolean.FALSE).toString();
            case FIX_STATUS:
                return getFixStatus(error);
            default:
                return StringUtils.EMPTY;
        }
    }

    /*
     * As Fix all tells: an error is fixed, not fixed when its fix has run without fixing it, or skipped when no fix has run
     * on it, for example because its check provides none.
     */
    private static String getFixStatus(ContentIntegrityError error) {
        if (error.isFixed()) return FIXED;
        return error.isFixFailed() ? NOT_FIXED : SKIPPED;
    }

    @Override
    public Map<String, Map<String, Long>> getPossibleValues(Collection<String> columns, boolean withErrorsOnly) {
        return CollectionUtils.emptyIfNull(columns).stream()
                .distinct()
                .collect(Collectors.toMap(Function.identity(),
                        name -> {
                            final List<ContentIntegrityError> errorsWithOtherFilters = getFilteredErrors(Collections.singleton(name));
                            final Map<String, Long> result = errorsWithOtherFilters.stream()
                                    .map(error -> columnValue(error, name))
                                    .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));

                            if (withErrorsOnly) return result;

                            allErrors.stream()
                                    .map(error -> columnValue(error, name))
                                    .distinct()
                                    .filter(val -> !result.containsKey(val))
                                    .forEach(val -> result.put(val, 0L));
                            return result;
                        },
                        (a, b) -> a,
                        LinkedHashMap::new));
    }

    @Override
    public ContentIntegrityError fixError(String errorID, List<String> values) throws RepositoryException {
        final ContentIntegrityError error = findError(errorID);
        if (error == null) return null;
        if (!error.isFixed()) {
            if (values == null) {
                service.fixError(error);
            } else {
                service.fixError(error, values);
            }
            // The outcome of the fix is stored with the results, in the JCR
            if (error.isFixed() || error.isFixFailed()) service.saveFixedErrors(results);
        }
        return error;
    }

    @Override
    public List<ContentIntegrityError> fixErrors(List<String> errorIDs, List<List<String>> values) throws RepositoryException {
        if (values != null && values.size() != errorIDs.size()) {
            throw new IllegalArgumentException("The values have to be given for each error, in the order of the IDs");
        }
        resultsService.checkFixAllNotRunning(getResultsID());
        final List<ContentIntegrityError> errors = new ArrayList<>(errorIDs.size());
        final List<List<String>> errorsValues = new ArrayList<>(errorIDs.size());
        for (int i = 0; i < errorIDs.size(); i++) {
            final ContentIntegrityError error = findError(errorIDs.get(i));
            if (error == null) continue;
            errors.add(error);
            errorsValues.add(values == null ? null : values.get(i));
        }
        try {
            service.fixErrors(errors, errorsValues);
        } finally {
            // The outcome of the fixes is stored with the results, in the JCR, including the one of the errors fixed before a failure
            if (errors.stream().anyMatch(e -> e.isFixed() || e.isFixFailed())) service.saveFixedErrors(results);
        }
        return errors;
    }

    @Override
    public FixAllOutcome fixAll() {
        resultsService.checkFixAllNotRunning(getResultsID());
        return fixAll(null);
    }

    /*
     * Fixes the errors matching the filters, and tells the listener of the execution which runs it in the background, if
     * any, after each error
     */
    FixAllOutcome fixAll(Consumer<FixAllOutcome> onProgress) {
        final FixAllOutcome outcome = new FixAllOutcome();
        try {
            // The errors whose fix copies a node from live to default come last: the errors of the copied node in live
            // are fixed first, so that the copy does not bring them to default, already fixed; and a node which another fix
            // deletes, such as the one of a ghost type named in the configuration of UndeclaredNodeTypesCheck, is not copied
            for (boolean copiesToDefault : new boolean[]{false, true}) {
                for (ContentIntegrityError error : filteredErrors) {
                    if (isFixCopyingToDefault(error) != copiesToDefault) continue;
                    fixInFixAll(error, outcome);
                    if (onProgress != null) onProgress.accept(outcome);
                }
            }
        } finally {
            // The outcome of the fixes is stored with the results, in the JCR, including the one of the errors fixed before a failure
            if (outcome.getFixed() > 0 || outcome.getFailed() > 0 || outcome.getSkipped() > 0) service.saveFixedErrors(results);
        }
        return outcome;
    }

    private static boolean isFixCopyingToDefault(ContentIntegrityError error) {
        return PublicationSanityLiveCheck.NO_DEFAULT_NODE.equals(error.getErrorType());
    }

    private void fixInFixAll(ContentIntegrityError error, FixAllOutcome outcome) {
        if (error.isFixed()) {
            outcome.addAlreadyFixed();
            return;
        }
        final FixSkipReason skipReason = getSkipReason(error);
        if (skipReason != null && error.isFixFailed()) {
            // Not run again, its earlier fix stays failed: counted as its chip tells it
            outcome.addFailed(error);
            return;
        }
        if (skipReason != null) {
            // Stored with the results, so that the skipped errors can be told from the ones which were never fixed
            error.setFixSkipReason(skipReason);
            outcome.addSkipped(skipReason);
            return;
        }
        service.fixError(error);
        if (error.isFixed()) outcome.addFixed();
        else outcome.addFailed(error);
    }

    /*
     * Why the fix of all the errors skips an error, null if it fixes it. An error whose fix takes values is fixed with values
     * chosen by an administrator. A fix can remove the node of another error of the list, which is then skipped.
     */
    private FixSkipReason getSkipReason(ContentIntegrityError error) {
        if (service.isFixable(error)) {
            try {
                return service.getFixValuesDefinition(error) == null ? null : FixSkipReason.TAKES_VALUES;
            } catch (RepositoryException e) {
                // The values of the fix cannot be read, for example on a translation which is not published anymore:
                // the fix would fail the same way, the error is skipped instead of being launched into a failure
                logger.debug("Impossible to read the values which fix the error {}", error.getErrorID(), e);
                return FixSkipReason.UNREADABLE_TARGET;
            }
        }
        final ContentIntegrityCheck check = service.getContentIntegrityCheck(error.getIntegrityCheckID());
        if (!(check instanceof ContentIntegrityCheck.SupportsIntegrityErrorFix) || !((ContentIntegrityCheck.SupportsIntegrityErrorFix) check).isFixable(error)) {
            return FixSkipReason.NO_FIX;
        }
        return Utils.isOnVirtualNode(error) ? FixSkipReason.VIRTUAL_NODE : FixSkipReason.NODE_NOT_FOUND;
    }
}
