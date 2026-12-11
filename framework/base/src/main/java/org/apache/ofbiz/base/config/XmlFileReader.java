package org.apache.ofbiz.base.config;

import java.io.IOException;
import java.net.URL;
import javax.xml.parsers.ParserConfigurationException;

import org.apache.ofbiz.base.util.Debug;
import org.apache.ofbiz.base.util.UtilURL;
import org.apache.ofbiz.base.util.UtilXml;
import org.xml.sax.SAXException;
import org.w3c.dom.Element;

/**
 * Small utility class for wrapping reading Xml files.
 * Mainly for testing purposes (mockito)
 */
public class XmlFileReader {
    public static final String MODULE = XmlFileReader.class.getName();

    public static Element read(String resourceName) {
        URL confUrl = UtilURL.fromResource(resourceName);
        if (confUrl == null) {
            Debug.logError("Could not find the " + resourceName + " file", MODULE);
            throw new RuntimeException("Could not find the " + resourceName + " file");
        }
        return readUrl(confUrl, resourceName);
    }

    /**
     * Reads an XML configuration file from an explicit {@link URL} (e.g. the {@code ofbiz-component.xml} file of a
     * component loaded from its root location on the file system).
     *
     * @param confUrl the URL of the XML file to read
     * @return the root element of the document
     */
    public static Element readUrl(URL confUrl) {
        return readUrl(confUrl, confUrl == null ? null : confUrl.toExternalForm());
    }

    private static Element readUrl(URL confUrl, String description) {
        try {
            return UtilXml.readXmlDocument(confUrl, true, true).getDocumentElement();
        } catch (ParserConfigurationException | IOException | SAXException | RuntimeException e) {
            Debug.logError("Exception thrown while reading " + description + ": " + e, MODULE);
            throw new RuntimeException(e);
        }
    }

}
