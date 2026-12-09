package org.jahia.modules.contentintegrity.mcp.support;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jahia.modules.contentintegrity.api.ContentIntegrityError;
import org.jahia.modules.contentintegrity.api.ContentIntegrityErrorType;
import org.jahia.modules.contentintegrity.api.ScanResultsDetails;
import java.util.Optional;

/**
 * Writes an error of the results as JSON. The fields set by the checks are at the top level. The fields which hold text
 * read from the content, such as the path of the node and the message, are in the field {@link UntrustedValues#FIELD}.
 */
public final class ErrorJson {

    private ErrorJson() {
    }

    public static ObjectNode summary(ScanResultsDetails details, ContentIntegrityError error, int maxValueLength) {
        final JsonNodeFactory factory = JsonNodeFactory.instance;
        final ObjectNode node = factory.objectNode();
        node.put("errorId", error.getErrorID());
        node.put("checkName", error.getIntegrityCheckName());
        node.put("checkId", error.getIntegrityCheckID());
        node.put("errorType", Optional.ofNullable(error.getErrorType()).map(ContentIntegrityErrorType::getKey).orElse(null));
        node.put("workspace", error.getWorkspace());
        node.put("locale", error.getLocale());
        node.put("nodePrimaryType", error.getPrimaryType());
        node.put("nodeId", error.getUuid());
        node.put("importError", Optional.ofNullable(error.getErrorType()).map(ContentIntegrityErrorType::isBlockingImport).orElse(Boolean.FALSE));
        node.put("fixStatus", details.getColumnValue(error, ScanResultsDetails.FIX_STATUS));

        final ObjectNode untrusted = factory.objectNode();
        untrusted.put("site", UntrustedValues.truncate(error.getSite(), maxValueLength));
        untrusted.put("path", UntrustedValues.truncate(error.getPath(), maxValueLength));
        untrusted.put("message", UntrustedValues.truncate(error.getConstraintMessage(), maxValueLength));
        node.set(UntrustedValues.FIELD, untrusted);
        return node;
    }
}
