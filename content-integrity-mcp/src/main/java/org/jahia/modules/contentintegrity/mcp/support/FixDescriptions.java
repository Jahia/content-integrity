package org.jahia.modules.contentintegrity.mcp.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import org.jahia.modules.contentintegrity.api.ContentIntegrityService;
import org.osgi.framework.Bundle;
import org.osgi.framework.FrameworkUtil;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;

/**
 * The descriptions of the fixes, in English, as the administration screen of content-integrity displays them. They are
 * read from the file {@code javascript/locales/en.json} of the bundle content-integrity, under the key
 * {@code label.fixDescription.<check name>.<error type>}.
 */
@Component(service = FixDescriptions.class, immediate = true)
public class FixDescriptions {

    private static final Logger logger = LoggerFactory.getLogger(FixDescriptions.class);
    private static final String LOCALE_FILE = "/javascript/locales/en.json";

    private JsonNode descriptions = MissingNode.getInstance();

    @Activate
    public void activate() {
        final Bundle bundle = FrameworkUtil.getBundle(ContentIntegrityService.class);
        final URL file = bundle == null ? null : bundle.getEntry(LOCALE_FILE);
        if (file == null) {
            logger.warn("The descriptions of the fixes are not available: {} is not found in the bundle content-integrity", LOCALE_FILE);
            return;
        }
        try (InputStream in = file.openStream()) {
            descriptions = new ObjectMapper().readTree(in).path("label").path("fixDescription");
        } catch (IOException e) {
            logger.warn("The descriptions of the fixes are not available: {} can't be read", LOCALE_FILE, e);
        }
    }

    /**
     * @return the description of the fix of an error type of a check, or null
     */
    public String get(String checkName, String errorType) {
        if (checkName == null || errorType == null) return null;
        final JsonNode description = descriptions.path(checkName).path(errorType);
        return description.isTextual() ? description.asText() : null;
    }
}
