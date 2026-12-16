package org.jahia.modules.contentintegrity.services.reporting;

import java.io.File;

public interface ReportWriter {

    boolean saveFile(String name, String extension, String contentType, File data);
}
