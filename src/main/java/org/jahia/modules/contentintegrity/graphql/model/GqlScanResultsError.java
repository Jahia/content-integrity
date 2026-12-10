package org.jahia.modules.contentintegrity.graphql.model;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import org.apache.commons.collections.MapUtils;
import org.apache.commons.lang.StringUtils;
import org.jahia.modules.contentintegrity.api.ContentIntegrityError;
import org.jahia.modules.contentintegrity.api.ContentIntegrityErrorType;
import org.jahia.modules.contentintegrity.api.ContentIntegrityService;
import org.jahia.modules.contentintegrity.api.FixSkipReason;
import org.jahia.modules.contentintegrity.services.Utils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.jcr.RepositoryException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

public class GqlScanResultsError {

    private static final Logger logger = LoggerFactory.getLogger(GqlScanResultsError.class);

    private final ContentIntegrityService service;
    private final ContentIntegrityError error;
    // Read once: the description of the values reads the node of the error
    private boolean fixValuesRead = false;
    private GqlFixValuesDefinition fixValues;

    public GqlScanResultsError(ContentIntegrityService service, ContentIntegrityError error) {
        this.service = service;
        this.error = error;
    }

    @GraphQLField
    @GraphQLDescription("True if the fix of the error has run, and has not fixed it")
    public boolean isFixFailed() {
        return error.isFixFailed() && !error.isFixed();
    }

    @GraphQLField
    @GraphQLDescription("Why the last fix of the error has failed, when it raised an exception: null otherwise, and once the results are read again")
    public String getFixFailureMessage() {
        return isFixFailed() ? error.getFixFailureMessage() : null;
    }

    @GraphQLField
    public String getCheckName() {
        return error.getIntegrityCheckName();
    }

    @GraphQLField
    public boolean isFixed() {
        return error.isFixed();
    }

    @GraphQLField
    @GraphQLDescription("True if the node of the error is virtual: served by an external provider, such as a mount point. Its errors are not fixed")
    public boolean isVirtualNode() {
        return Utils.isOnVirtualNode(error);
    }

    @GraphQLField
    @GraphQLDescription("True if the node of the error still exists in its workspace. A node removed since the scan, for example by the fix of another error, leaves nothing to fix")
    public boolean isNodeExists() {
        return Utils.errorNodeExists(error);
    }

    @GraphQLField
    @GraphQLDescription("True if the check which has detected the error provides a fix for it, the error is not fixed yet, its node is not virtual, and it still exists")
    public boolean isFixable() {
        return !error.isFixed() && service.isFixable(error);
    }

    @GraphQLField
    @GraphQLDescription("True if the fix of the error takes values, which are described by the field 'fixValues'. Reads the node of the error")
    public boolean isFixWithValues() {
        return getFixValues() != null;
    }

    @GraphQLField
    @GraphQLDescription("The values to provide to fix the error, null if its fix doesn't take values. Reads the node of the error")
    public GqlFixValuesDefinition getFixValues() {
        if (!fixValuesRead) {
            fixValuesRead = true;
            fixValues = null;
            if (!error.isFixed()) {
                try {
                    fixValues = Optional.ofNullable(service.getFixValuesDefinition(error))
                            .map(GqlFixValuesDefinition::new)
                            .orElse(null);
                } catch (RepositoryException e) {
                    // The error is displayed as skipped rather than as a fix without values: the fix of all the
                    // errors skips an unreadable target with the reason UNREADABLE_TARGET
                    logger.warn("Impossible to read the values which fix the error {}", error.getErrorID(), e);
                    error.setFixSkipReason(FixSkipReason.UNREADABLE_TARGET);
                }
            }
        }
        return fixValues;
    }

    @GraphQLField
    @GraphQLDescription("Why the fix of all the errors has skipped the error, null if it was not skipped: NO_FIX, TAKES_VALUES, " +
            "VIRTUAL_NODE, NODE_NOT_FOUND or UNREADABLE_TARGET. Kept with the stored results")
    public String getFixSkipReason() {
        return Optional.ofNullable(error.getFixSkipReason()).map(FixSkipReason::name).orElse(null);
    }

    @GraphQLField
    @GraphQLName("id")
    public String getErrorID() {
        return error.getErrorID();
    }

    @GraphQLField
    public String getErrorType() {
        return Optional.ofNullable(error.getErrorType()).map(ContentIntegrityErrorType::getKey).orElse(StringUtils.EMPTY);
    }

    @GraphQLField
    public String getWorkspace() {
        return error.getWorkspace();
    }

    @GraphQLField
    public String getNodeId() {
        return error.getUuid();
    }

    @GraphQLField
    public String getNodePath() {
        return error.getPath();
    }

    @GraphQLField
    public String getSite() {
        return error.getSite();
    }

    @GraphQLField
    public String getNodePrimaryType() {
        return error.getPrimaryType();
    }

    @GraphQLField
    public String getNodeMixins() {
        return error.getMixins();
    }

    @GraphQLField
    public String getLocale() {
        return error.getLocale();
    }

    @GraphQLField
    public String getMessage() {
        return error.getConstraintMessage();
    }

    @GraphQLField
    public List<GqlScanResultsErrorExtraInfo> getExtraInfos() {
        return error.getAllExtraInfos().entrySet().stream()
                .map(e -> new GqlScanResultsErrorExtraInfo(e.getKey(), e.getKey(), e.getValue()))
                .collect(Collectors.toList());
    }

    @GraphQLField
    public String getExtraInfosString() {
        final Map<String, Object> infos = error.getAllExtraInfos();
        if (MapUtils.isEmpty(infos)) return StringUtils.EMPTY;
        return infos.toString();
    }

    @GraphQLField
    public Boolean getImportError() {
        return Optional.ofNullable(error.getErrorType()).map(ContentIntegrityErrorType::isBlockingImport).orElse(Boolean.FALSE);
    }
}
