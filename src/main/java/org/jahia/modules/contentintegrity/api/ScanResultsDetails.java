package org.jahia.modules.contentintegrity.api;

import javax.jcr.RepositoryException;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * The errors of stored results which match filters, and the fixes of these errors. An object of this type is created by
 * {@link ScanResultsService#getScanResultsDetails}, and reads the results once.
 * <p>
 * A filter is written {@code <column>;<value>}, and an error matches it when its value in the column is the given one.
 * The columns are listed in {@link #COLUMNS}.
 * <p>
 * This object checks no permission: the caller checks that the current user may read the results, and fix their errors.
 */
public interface ScanResultsDetails {

    String CHECK_NAME = "checkName";
    String ERROR_TYPE = "errorType";
    String WORKSPACE = "workspace";
    String SITE = "site";
    String NODE_PRIMARY_TYPE = "nodePrimaryType";
    String LOCALE = "locale";
    String MESSAGE = "message";
    String IMPORT_ERROR = "importError";
    /**
     * The outcome of the fix of an error: {@link #FIXED}, {@link #NOT_FIXED} when its fix has run without fixing it, or
     * {@link #SKIPPED} when no fix has run on it
     */
    String FIX_STATUS = "fixStatus";
    List<String> COLUMNS = Collections.unmodifiableList(Arrays.asList(CHECK_NAME, ERROR_TYPE, WORKSPACE, SITE, NODE_PRIMARY_TYPE, LOCALE,
            MESSAGE, IMPORT_ERROR, FIX_STATUS));

    String FIXED = "fixed";
    String SKIPPED = "skipped";
    String NOT_FIXED = "notFixed";

    ContentIntegrityResults getResults();

    String getResultsID();

    /**
     * @return the errors which match the filters, sorted by workspace then by path, so that the errors of a node follow
     * each other
     */
    List<ContentIntegrityError> getErrors();

    /**
     * @return the number of errors which match the filters
     */
    int getErrorCount();

    /**
     * @return the number of errors of the results, whatever the filters
     */
    int getTotalErrorCount();

    /**
     * @return the error with this identifier among the ones which match the filters, or null
     */
    ContentIntegrityError getError(String errorID);

    /**
     * @return the errors of a node, whatever the filters, in the order of the scan
     */
    List<ContentIntegrityError> getNodeErrors(String workspace, String path);

    /**
     * @return the value of an error in a column of {@link #COLUMNS}, an empty string for an unknown column
     */
    String getColumnValue(ContentIntegrityError error, String column);

    /**
     * Counts the errors by value, for each column. The count of a column applies the filters on the other columns only.
     *
     * @param withErrorsOnly false to also list, with a count of 0, the values which only the errors filtered out have
     * @return the number of errors of each value, by column
     */
    Map<String, Map<String, Long>> getPossibleValues(Collection<String> columns, boolean withErrorsOnly);

    /**
     * Fixes an error of the results, whatever the filters, and stores the outcome with the results. An error already
     * fixed is left as it is.
     *
     * @param values the values to fix the error with, when its fix takes values, or null
     * @return the error, or null if the results have none with this identifier
     * @throws RepositoryException if the values are invalid, or if the fix fails, with a message which explains why
     */
    ContentIntegrityError fixError(String errorID, List<String> values) throws RepositoryException;

    /**
     * Fixes several errors of the results together, whatever the filters, and stores the outcome with the results. The
     * errors of a node can block each other, such as two missing mandatory properties: the node is saved once.
     *
     * @param values the values of each error, in the order of the identifiers: null for an error fixed without values.
     *               Null when no error takes values
     * @return the errors found, in the order of the identifiers. An unknown identifier is skipped
     * @throws IllegalArgumentException  if the number of values does not match the number of identifiers
     * @throws FixAllRunningException    if a fix of all the errors runs on these results
     * @throws RepositoryException       if the values are invalid, or if the fix fails, with a message which explains why
     */
    List<ContentIntegrityError> fixErrors(List<String> errorIDs, List<List<String>> values) throws RepositoryException;

    /**
     * Fixes the errors which match the filters, one by one, each with the fix of its check, and stores the outcome with
     * the results. The errors already fixed, the ones whose fix takes values, and the ones which have no fix are skipped.
     *
     * @throws FixAllRunningException if a fix of all the errors runs on these results
     */
    FixAllOutcome fixAll();
}
