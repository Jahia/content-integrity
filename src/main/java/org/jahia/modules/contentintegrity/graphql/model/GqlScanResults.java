package org.jahia.modules.contentintegrity.graphql.model;

import graphql.ErrorType;
import graphql.annotations.annotationTypes.GraphQLDefaultValue;
import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import graphql.annotations.annotationTypes.GraphQLNonNull;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang.StringUtils;
import org.jahia.modules.contentintegrity.api.ContentIntegrityCheck;
import org.jahia.modules.contentintegrity.api.ContentIntegrityError;
import org.jahia.modules.contentintegrity.api.FixSkipReason;
import org.jahia.modules.contentintegrity.api.ContentIntegrityErrorType;
import org.jahia.modules.contentintegrity.api.ContentIntegrityService;
import org.jahia.modules.contentintegrity.services.ContentIntegrityResults;
import org.jahia.modules.contentintegrity.services.Utils;
import org.jahia.modules.contentintegrity.services.checks.PublicationSanityLiveCheck;
import org.jahia.modules.graphql.provider.dxm.BaseGqlClientException;
import org.jahia.modules.graphql.provider.dxm.node.GqlJcrWrongInputException;
import org.jahia.modules.graphql.provider.dxm.util.GqlUtils;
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
import java.util.function.Function;
import java.util.stream.Collectors;

public class GqlScanResults {

    public static final String FILTERS_DESCRIPTION = "Filters of the errors, each written column;value. A column given several " +
            "times matches any of its values, and an error must match every filtered column";
    private static final Logger logger = LoggerFactory.getLogger(GqlScanResults.class);

    private static final int MAX_PAGE_SIZE = 100;
    private static final String FIX_STATUS = "fixStatus";
    private static final String FIXED = "fixed";
    private static final String SKIPPED = "skipped";
    private static final String NOT_FIXED = "notFixed";

    private final List<ContentIntegrityError> filteredErrors;
    private final List<ContentIntegrityError> allErrors;
    private final int errorCount, totalErrorCount;
    private final Collection<String> currentFilters;
    private final List<GqlScanReportFile> reports;
    private final ContentIntegrityService service;
    private final ContentIntegrityResults results;

    public GqlScanResults(ContentIntegrityService service, String id, Collection<String> filters) {
        this.service = service;
        final ContentIntegrityResults all = service.getTestResults(id);
        results = all;
        if (all == null) {
            allErrors = null;
            filteredErrors = null;
            errorCount = 0;
            totalErrorCount = 0;
            currentFilters = null;
            reports = new ArrayList<>();

            return;
        }

        currentFilters = filters;
        allErrors = all.getErrors();
        filteredErrors = sortByNode(getFilteredErrors(null));
        errorCount = filteredErrors.size();
        totalErrorCount = all.getErrors().size();
        reports = all.getReports().stream()
                .map(GqlScanReportFile::new)
                .collect(Collectors.toList());
    }

    /*
     * The errors of a node are displayed together, by workspace then by path, in the order of the scan: a node is saved only
     * once all its errors which can block each other are fixed, such as two missing mandatory properties.
     */
    private static List<ContentIntegrityError> sortByNode(List<ContentIntegrityError> errors) {
        final List<ContentIntegrityError> sorted = new ArrayList<>(errors);
        sorted.sort(Comparator.comparing(ContentIntegrityError::getWorkspace, Comparator.nullsFirst(Comparator.<String>naturalOrder()))
                .thenComparing(ContentIntegrityError::getPath, Comparator.nullsFirst(GqlScanResults::comparePaths)));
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
        if (CollectionUtils.isEmpty(currentFilters)) return allErrors;

        final Map<String, Set<String>> filtersMap = parseFilters(currentFilters, ignoredFilters);

        return allErrors.stream()
                .filter(error ->
                        filtersMap.entrySet().stream().allMatch(filter -> filter.getValue().contains(getColumnValue(error, filter.getKey())))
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

    public boolean isValid() {
        return filteredErrors != null;
    }

    @GraphQLField
    public List<GqlScanReportFile> getReports() {
        return reports;
    }

    @GraphQLField
    public Collection<GqlScanResultsError> getErrors(@GraphQLName("offset") @GraphQLNonNull int offset, @GraphQLName("pageSize") @GraphQLNonNull int pageSize) {
        if (offset < 0 || offset >= getErrorCount() || pageSize < 1) return CollectionUtils.emptyCollection();

        return filteredErrors.stream()
                .skip(offset)
                .limit(Math.min(pageSize, MAX_PAGE_SIZE))
                .map(error -> new GqlScanResultsError(service, error))
                .collect(Collectors.toList());
    }

    @GraphQLField
    public int getErrorCount() {
        return errorCount;
    }

    @GraphQLField
    public int getTotalErrorCount() {
        return totalErrorCount;
    }

    @GraphQLField
    public GqlScanResultsError getErrorById(@GraphQLName("id") String id) {
        return filteredErrors.stream()
                .filter(e -> StringUtils.equals(e.getErrorID(), id))
                .map(error -> new GqlScanResultsError(service, error))
                .findFirst().orElse(null);
    }

    public GqlScanResultsError fixError(String id, List<String> values) {
        checkFixPermission();
        final ContentIntegrityError error = allErrors.stream()
                .filter(e -> StringUtils.equals(e.getErrorID(), id))
                .findFirst().orElse(null);
        if (error == null) return null;
        if (!error.isFixed()) {
            if (values == null) {
                service.fixError(error);
            } else {
                try {
                    service.fixError(error, values);
                } catch (RepositoryException e) {
                    throw new GqlJcrWrongInputException(e.getMessage());
                }
            }
            // The outcome of the fix is stored with the results, in the JCR
            if (error.isFixed() || error.isFixFailed()) service.saveFixedErrors(results);
        }
        return new GqlScanResultsError(service, error);
    }

    @GraphQLField
    @GraphQLDescription("The errors of a node, whatever the filters, in the order of the scan")
    public List<GqlScanResultsError> getNodeErrors(@GraphQLName("workspace") @GraphQLNonNull String workspace,
                                                   @GraphQLName("path") @GraphQLNonNull String path) {
        if (allErrors == null) return Collections.emptyList();
        return allErrors.stream()
                .filter(e -> StringUtils.equals(e.getWorkspace(), workspace) && StringUtils.equals(e.getPath(), path))
                .map(error -> new GqlScanResultsError(service, error))
                .collect(Collectors.toList());
    }

    public List<GqlScanResultsError> fixErrors(List<String> ids, List<List<String>> values) {
        checkFixPermission();
        if (values != null && values.size() != ids.size()) {
            throw new GqlJcrWrongInputException("The values have to be given for each error, in the order of the IDs");
        }
        GqlFixAllExecution.checkNotRunning(getResultsID());
        final List<ContentIntegrityError> errors = new ArrayList<>(ids.size());
        final List<List<String>> errorsValues = new ArrayList<>(ids.size());
        for (int i = 0; i < ids.size(); i++) {
            final String id = ids.get(i);
            final Optional<ContentIntegrityError> error = allErrors == null ? Optional.empty() : allErrors.stream()
                    .filter(e -> StringUtils.equals(e.getErrorID(), id))
                    .findFirst();
            if (!error.isPresent()) continue;
            errors.add(error.get());
            errorsValues.add(values == null ? null : values.get(i));
        }
        try {
            service.fixErrors(errors, errorsValues);
        } catch (RepositoryException e) {
            throw new GqlJcrWrongInputException(e.getMessage());
        } finally {
            // The outcome of the fixes is stored with the results, in the JCR, including the one of the errors fixed before a failure
            if (errors.stream().anyMatch(e -> e.isFixed() || e.isFixFailed())) service.saveFixedErrors(results);
        }
        return errors.stream().map(error -> new GqlScanResultsError(service, error)).collect(Collectors.toList());
    }

    public GqlFixAllErrorsResult fixAllErrors() {
        checkFixPermission();
        if (filteredErrors == null) return new GqlFixAllErrorsResult();
        GqlFixAllExecution.checkNotRunning(getResultsID());
        return fixAll(null);
    }

    public String startFixAllErrors() {
        checkFixPermission();
        if (filteredErrors == null) return null;
        return GqlFixAllExecution.start(this);
    }

    /*
     * Fixes the errors matching the filters, and tells the execution which runs it in the background, if any, after each error
     */
    GqlFixAllErrorsResult fixAll(GqlFixAllExecution execution) {
        final GqlFixAllErrorsResult result = new GqlFixAllErrorsResult();
        if (filteredErrors == null) return result;

        try {
            // The errors whose fix copies a node from live to default come last: the errors of the copied node in live
            // are fixed first, so that the copy does not bring them to default, already fixed; and a node which another fix
            // deletes, such as the one of a ghost type named in the configuration of UndeclaredNodeTypesCheck, is not copied
            for (boolean copiesToDefault : new boolean[]{false, true}) {
                for (ContentIntegrityError error : filteredErrors) {
                    if (isFixCopyingToDefault(error) != copiesToDefault) continue;
                    fixInFixAll(error, result);
                    if (execution != null) execution.onProgress(result);
                }
            }
        } finally {
            // The outcome of the fixes is stored with the results, in the JCR, including the one of the errors fixed before a failure
            if (result.getFixed() > 0 || result.getFailed() > 0 || result.getSkipped() > 0) service.saveFixedErrors(results);
        }
        return result;
    }

    private static boolean isFixCopyingToDefault(ContentIntegrityError error) {
        return PublicationSanityLiveCheck.NO_DEFAULT_NODE.equals(error.getErrorType());
    }

    private void fixInFixAll(ContentIntegrityError error, GqlFixAllErrorsResult result) {
        if (error.isFixed()) {
            result.addAlreadyFixed();
            return;
        }
        final FixSkipReason skipReason = getSkipReason(error);
        if (skipReason != null && error.isFixFailed()) {
            // Not run again, its earlier fix stays failed: counted as its chip tells it
            result.addFailed(error);
            return;
        }
        if (skipReason != null) {
            // Stored with the results, so that the skipped errors can be told from the ones which were never fixed
            error.setFixSkipReason(skipReason);
            result.addSkipped(skipReason);
            return;
        }
        service.fixError(error);
        if (error.isFixed()) result.addFixed();
        else result.addFailed(error);
    }

    String getResultsID() {
        return results == null ? null : results.getID();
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

    private static void checkFixPermission() {
        if (!Utils.canFixErrors()) {
            throw new BaseGqlClientException("The current user is not allowed to fix the errors: the permission " + Utils.FIX_PERMISSION + " is required", ErrorType.DataFetchingException);
        }
    }

    @GraphQLField
    public Collection<GqlScanResultsColumn> getPossibleValues(@GraphQLName("names") Collection<String> cols,
                                                              @GraphQLName("withErrorsOnly") @GraphQLDefaultValue(GqlUtils.SupplierFalse.class) Boolean withErrorsOnly) {
        final boolean withErrorsOnlyValue = Boolean.TRUE.equals(withErrorsOnly);
        final Map<String, Map<String, Long>> columnsData = CollectionUtils.emptyIfNull(cols).stream()
                .distinct()
                .collect(Collectors.toMap(Function.identity(),
                        name -> {
                            final List<ContentIntegrityError> errorsWithOtherFilters = getFilteredErrors(Collections.singleton(name));
                            final Map<String, Long> result = errorsWithOtherFilters.stream()
                                    .map(error -> getColumnValue(error, name))
                                    .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));

                            if (withErrorsOnlyValue) return result;

                            allErrors.stream()
                                    .map(error -> getColumnValue(error, name))
                                    .distinct()
                                    .filter(val -> !result.containsKey(val))
                                    .forEach(val -> result.put(val, 0L));
                            return result;
                        }
                ));

        return columnsData.entrySet().stream()
                .map(column -> new GqlScanResultsColumn(column.getKey(), column.getValue()))
                .collect(Collectors.toList());
    }

    /**
     * The value of a column of an error, offered and filtered as it is. A missing value is the empty value, as the UI tells it.
     */
    static String getColumnValue(ContentIntegrityError error, String column) {
        return StringUtils.defaultString(readColumnValue(error, column));
    }

    private static String readColumnValue(ContentIntegrityError error, String column) {
        switch (column) {
            case "checkName":
                return error.getIntegrityCheckName();
            case "errorType":
                return Optional.ofNullable(error.getErrorType()).map(ContentIntegrityErrorType::getKey).orElse(StringUtils.EMPTY);
            case "workspace":
                return error.getWorkspace();
            case "site":
                return error.getSite();
            case "nodePrimaryType":
                return error.getPrimaryType();
            case "locale":
                return error.getLocale();
            case "message":
                return error.getConstraintMessage();
            case "importError":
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
}
