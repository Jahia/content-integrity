package org.jahia.modules.contentintegrity.graphql.model;

import graphql.ErrorType;
import graphql.annotations.annotationTypes.GraphQLDefaultValue;
import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import graphql.annotations.annotationTypes.GraphQLNonNull;
import org.apache.commons.collections4.CollectionUtils;
import org.jahia.modules.contentintegrity.api.ContentIntegrityError;
import org.jahia.modules.contentintegrity.api.ContentIntegrityService;
import org.jahia.modules.contentintegrity.api.FixAllRunningException;
import org.jahia.modules.contentintegrity.api.ScanResultsDetails;
import org.jahia.modules.contentintegrity.api.ScanResultsService;
import org.jahia.modules.contentintegrity.services.Utils;
import org.jahia.modules.graphql.provider.dxm.BaseGqlClientException;
import org.jahia.modules.graphql.provider.dxm.node.GqlJcrWrongInputException;
import org.jahia.modules.graphql.provider.dxm.util.GqlUtils;

import javax.jcr.RepositoryException;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;

/**
 * The errors of stored results which match filters, read and fixed through the {@link ScanResultsService}
 */
public class GqlScanResults {

    public static final String FILTERS_DESCRIPTION = "Filters of the errors, each written column;value. A column given several " +
            "times matches any of its values, and an error must match every filtered column";
    private static final int MAX_PAGE_SIZE = 100;

    private final ContentIntegrityService service;
    private final ScanResultsService resultsService;
    private final ScanResultsDetails details;
    private final List<GqlScanReportFile> reports;

    public GqlScanResults(ContentIntegrityService service, ScanResultsService resultsService, ScanResultsDetails details) {
        this.service = service;
        this.resultsService = resultsService;
        this.details = details;
        reports = details.getResults().getReports().stream()
                .map(GqlScanReportFile::new)
                .collect(Collectors.toList());
    }

    @GraphQLField
    public List<GqlScanReportFile> getReports() {
        return reports;
    }

    @GraphQLField
    public Collection<GqlScanResultsError> getErrors(@GraphQLName("offset") @GraphQLNonNull int offset, @GraphQLName("pageSize") @GraphQLNonNull int pageSize) {
        if (offset < 0 || offset >= getErrorCount() || pageSize < 1) return CollectionUtils.emptyCollection();

        return details.getErrors().stream()
                .skip(offset)
                .limit(Math.min(pageSize, MAX_PAGE_SIZE))
                .map(this::wrap)
                .collect(Collectors.toList());
    }

    @GraphQLField
    public int getErrorCount() {
        return details.getErrorCount();
    }

    @GraphQLField
    public int getTotalErrorCount() {
        return details.getTotalErrorCount();
    }

    @GraphQLField
    public GqlScanResultsError getErrorById(@GraphQLName("id") String id) {
        final ContentIntegrityError error = details.getError(id);
        return error == null ? null : wrap(error);
    }

    @GraphQLField
    @GraphQLDescription("The errors of a node, whatever the filters, in the order of the scan")
    public List<GqlScanResultsError> getNodeErrors(@GraphQLName("workspace") @GraphQLNonNull String workspace,
                                                   @GraphQLName("path") @GraphQLNonNull String path) {
        return details.getNodeErrors(workspace, path).stream().map(this::wrap).collect(Collectors.toList());
    }

    public GqlScanResultsError fixError(String id, List<String> values) {
        checkFixPermission();
        try {
            final ContentIntegrityError error = details.fixError(id, values);
            return error == null ? null : wrap(error);
        } catch (RepositoryException e) {
            throw new GqlJcrWrongInputException(e.getMessage());
        }
    }

    public List<GqlScanResultsError> fixErrors(List<String> ids, List<List<String>> values) {
        checkFixPermission();
        try {
            return details.fixErrors(ids, values).stream().map(this::wrap).collect(Collectors.toList());
        } catch (FixAllRunningException e) {
            throw new BaseGqlClientException(e.getMessage(), ErrorType.DataFetchingException);
        } catch (IllegalArgumentException | RepositoryException e) {
            throw new GqlJcrWrongInputException(e.getMessage());
        }
    }

    public GqlFixAllErrorsResult fixAllErrors() {
        checkFixPermission();
        try {
            return new GqlFixAllErrorsResult(details.fixAll());
        } catch (FixAllRunningException e) {
            throw new BaseGqlClientException(e.getMessage(), ErrorType.DataFetchingException);
        }
    }

    public String startFixAllErrors() {
        checkFixPermission();
        try {
            return resultsService.startFixAll(details);
        } catch (FixAllRunningException e) {
            throw new BaseGqlClientException(e.getMessage(), ErrorType.DataFetchingException);
        }
    }

    private static void checkFixPermission() {
        if (!Utils.canFixErrors()) {
            throw new BaseGqlClientException("The current user is not allowed to fix the errors: the permission " + Utils.FIX_PERMISSION + " is required", ErrorType.DataFetchingException);
        }
    }

    @GraphQLField
    public Collection<GqlScanResultsColumn> getPossibleValues(@GraphQLName("names") Collection<String> cols,
                                                              @GraphQLName("withErrorsOnly") @GraphQLDefaultValue(GqlUtils.SupplierFalse.class) Boolean withErrorsOnly) {
        return details.getPossibleValues(cols, Boolean.TRUE.equals(withErrorsOnly)).entrySet().stream()
                .map(column -> new GqlScanResultsColumn(column.getKey(), column.getValue()))
                .collect(Collectors.toList());
    }

    private GqlScanResultsError wrap(ContentIntegrityError error) {
        return new GqlScanResultsError(service, error);
    }
}
