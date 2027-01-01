package com.openkindlerss.epub.adapter;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.ErrorHandler;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;

/**
 * 生成后 EPUB 结构校验：检查 ZIP 首项 mimetype（STORED、无 extra 字段）、路径安全、XML 良构、
 * container 根文件、OPF 唯一标识/元数据/manifest/spine、nav 本地链接与 XHTML 本地图片引用。
 *
 * <p>该校验在内存中完成，不执行外部程序、不访问网络；EPUBCheck 作为独立验收/测试工具运行。
 *
 * @author zhangjie
 */
final class EpubValidator {

    private static final String CONTAINER_NS = "urn:oasis:names:tc:opendocument:xmlns:container";
    private static final String OPF_NS = "http://www.idpf.org/2007/opf";
    private static final String DC_NS = "http://purl.org/dc/elements/1.1/";
    private static final String XHTML_NS = "http://www.w3.org/1999/xhtml";
    private static final String EPUB_OPS_NS = "http://www.idpf.org/2007/ops";
    private static final String MIMETYPE = "application/epub+zip";

    private EpubValidator() {
    }

    /**
     * 校验 EPUB ZIP 字节；不合法时抛出 {@link InvalidEpubException}。
     */
    static void validate(byte[] epubBytes, Set<String> expectedFiles) {
        Map<String, byte[]> files = readZip(epubBytes);
        if (!files.keySet().equals(expectedFiles)) {
            throw new InvalidEpubException("EPUB entries do not match expected manifest files");
        }
        for (Map.Entry<String, byte[]> file : files.entrySet()) {
            if (isXmlFile(file.getKey())) {
                parseXml(file.getValue(), file.getKey());
            }
        }
        Document container = parseXml(required(files, "META-INF/container.xml"), "META-INF/container.xml");
        validateContainer(container, files);
        Document opf = parseXml(required(files, "EPUB/package.opf"), "EPUB/package.opf");
        validatePackage(opf, files);
        validateNav(parseXml(required(files, "EPUB/nav.xhtml"), "EPUB/nav.xhtml"), files);
        validateXhtmlImages(files);
    }

    private static Map<String, byte[]> readZip(byte[] epubBytes) {
        Map<String, byte[]> files = new LinkedHashMap<>();
        boolean first = true;
        try (ZipInputStream zip = new ZipInputStream(
            new ByteArrayInputStream(epubBytes), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName();
                validateName(name);
                if (first) {
                    first = false;
                    if (!"mimetype".equals(name)) {
                        throw new InvalidEpubException("mimetype must be the first ZIP entry");
                    }
                    if (entry.getMethod() != ZipEntry.STORED) {
                        throw new InvalidEpubException("mimetype must be STORED");
                    }
                    if (entry.getExtra() != null && entry.getExtra().length > 0) {
                        throw new InvalidEpubException("mimetype must not have an extra field");
                    }
                    byte[] mime = readEntry(zip);
                    if (!MIMETYPE.equals(new String(mime, StandardCharsets.US_ASCII))) {
                        throw new InvalidEpubException("mimetype content is invalid");
                    }
                    files.put(name, mime);
                } else {
                    if (files.containsKey(name)) {
                        throw new InvalidEpubException("Duplicate ZIP entry: " + name);
                    }
                    files.put(name, readEntry(zip));
                }
                zip.closeEntry();
            }
        } catch (IOException exception) {
            throw new InvalidEpubException("Unable to read EPUB ZIP", exception);
        }
        if (first) {
            throw new InvalidEpubException("EPUB ZIP is empty");
        }
        return files;
    }

    private static byte[] readEntry(ZipInputStream zip) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = zip.read(buffer)) >= 0) {
            if (read > 0) {
                output.write(buffer, 0, read);
            }
        }
        return output.toByteArray();
    }

    private static void validateName(String name) {
        if (name == null || name.isBlank() || name.startsWith("/") || name.contains("\\")
            || name.contains("\0")) {
            throw new InvalidEpubException("Unsafe ZIP entry name");
        }
        String[] segments = name.split("/");
        for (String segment : segments) {
            if (segment.isEmpty() || "..".equals(segment) || ".".equals(segment)) {
                throw new InvalidEpubException("Unsafe ZIP entry path");
            }
        }
    }

    private static void validateContainer(Document container, Map<String, byte[]> files) {
        if (!CONTAINER_NS.equals(container.getDocumentElement().getNamespaceURI())) {
            throw new InvalidEpubException("container.xml namespace is invalid");
        }
        NodeList rootfiles = container.getElementsByTagNameNS(CONTAINER_NS, "rootfile");
        if (rootfiles.getLength() == 0) {
            throw new InvalidEpubException("container.xml has no rootfile");
        }
        boolean packageFound = false;
        for (int index = 0; index < rootfiles.getLength(); index++) {
            Element rootfile = (Element) rootfiles.item(index);
            String path = rootfile.getAttribute("full-path");
            String mediaType = rootfile.getAttribute("media-type");
            if ("EPUB/package.opf".equals(path)
                && "application/oebps-package+xml".equals(mediaType)
                && files.containsKey(path)) {
                packageFound = true;
            }
        }
        if (!packageFound) {
            throw new InvalidEpubException("container.xml rootfile does not point to package.opf");
        }
    }

    private static void validatePackage(Document opf, Map<String, byte[]> files) {
        Element root = opf.getDocumentElement();
        if (!OPF_NS.equals(root.getNamespaceURI()) || !"package".equals(root.getLocalName())) {
            throw new InvalidEpubException("OPF package element is invalid");
        }
        if (!"3.0".equals(root.getAttribute("version"))) {
            throw new InvalidEpubException("OPF version must be 3.0");
        }
        String uniqueId = root.getAttribute("unique-identifier");
        if (uniqueId.isBlank()) {
            throw new InvalidEpubException("OPF unique-identifier is missing");
        }
        Element metadata = firstElement(root, OPF_NS, "metadata");
        Element identifier = firstElement(metadata, DC_NS, "identifier");
        if (identifier == null || !uniqueId.equals(identifier.getAttribute("id"))
            || identifier.getTextContent().isBlank()) {
            throw new InvalidEpubException("OPF identifier is invalid");
        }
        Element title = firstElement(metadata, DC_NS, "title");
        if (title == null || title.getTextContent().isBlank()) {
            throw new InvalidEpubException("OPF title is missing");
        }
        Element language = firstElement(metadata, DC_NS, "language");
        if (language == null || language.getTextContent().isBlank()) {
            throw new InvalidEpubException("OPF language is missing");
        }
        boolean hasModified = false;
        NodeList metas = metadata.getElementsByTagNameNS(OPF_NS, "meta");
        for (int index = 0; index < metas.getLength(); index++) {
            Element meta = (Element) metas.item(index);
            if ("dcterms:modified".equals(meta.getAttribute("property"))) {
                if (!meta.getTextContent().matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z")) {
                    throw new InvalidEpubException("OPF dcterms:modified format is invalid");
                }
                hasModified = true;
            }
        }
        if (!hasModified) {
            throw new InvalidEpubException("OPF dcterms:modified is missing");
        }

        Element manifest = firstElement(root, OPF_NS, "manifest");
        if (manifest == null) {
            throw new InvalidEpubException("OPF manifest is missing");
        }
        Map<String, String> manifestTypes = new HashMap<>();
        Set<String> manifestPaths = new HashSet<>();
        boolean hasNav = false;
        boolean hasCover = false;
        NodeList items = manifest.getElementsByTagNameNS(OPF_NS, "item");
        for (int index = 0; index < items.getLength(); index++) {
            Element item = (Element) items.item(index);
            String id = item.getAttribute("id");
            String href = item.getAttribute("href");
            String mediaType = item.getAttribute("media-type");
            String properties = item.getAttribute("properties");
            if (id.isBlank() || href.isBlank() || mediaType.isBlank()
                || manifestTypes.put(id, mediaType) != null) {
                throw new InvalidEpubException("OPF manifest item is invalid");
            }
            String resolved = resolvePath("EPUB", href);
            if (!files.containsKey(resolved)) {
                throw new InvalidEpubException("OPF manifest item target is missing");
            }
            manifestPaths.add(resolved);
            if (resolved.startsWith("EPUB/images/")
                && !"image/png".equals(mediaType)
                && !"image/jpeg".equals(mediaType)) {
                throw new InvalidEpubException("OPF image item media type is invalid");
            }
            if (containsProperty(properties, "nav")) {
                hasNav = true;
            }
            if (containsProperty(properties, "cover-image")) {
                hasCover = true;
            }
        }
        if (!hasNav || !hasCover) {
            throw new InvalidEpubException("OPF must declare nav and cover-image items");
        }
        for (String path : files.keySet()) {
            if (path.startsWith("EPUB/images/") && !manifestPaths.contains(path)) {
                throw new InvalidEpubException("EPUB image file is not declared in manifest");
            }
        }

        Element spine = firstElement(root, OPF_NS, "spine");
        if (spine == null) {
            throw new InvalidEpubException("OPF spine is missing");
        }
        NodeList itemrefs = spine.getElementsByTagNameNS(OPF_NS, "itemref");
        if (itemrefs.getLength() == 0) {
            throw new InvalidEpubException("OPF spine is empty");
        }
        Set<String> spineIds = new HashSet<>();
        for (int index = 0; index < itemrefs.getLength(); index++) {
            String idref = ((Element) itemrefs.item(index)).getAttribute("idref");
            if (!manifestTypes.containsKey(idref) || !spineIds.add(idref)) {
                throw new InvalidEpubException("OPF spine itemref is invalid");
            }
        }
    }

    private static void validateNav(Document navDocument, Map<String, byte[]> files) {
        Element root = navDocument.getDocumentElement();
        if (!XHTML_NS.equals(root.getNamespaceURI())) {
            throw new InvalidEpubException("nav.xhtml namespace is invalid");
        }
        NodeList navs = navDocument.getElementsByTagNameNS(XHTML_NS, "nav");
        boolean tocFound = false;
        for (int index = 0; index < navs.getLength(); index++) {
            Element nav = (Element) navs.item(index);
            String type = nav.getAttributeNS(EPUB_OPS_NS, "type");
            if ("toc".equals(type)) {
                tocFound = true;
                break;
            }
        }
        if (!tocFound) {
            throw new InvalidEpubException("nav.xhtml has no toc navigation");
        }
        NodeList links = navDocument.getElementsByTagNameNS(XHTML_NS, "a");
        if (links.getLength() == 0) {
            throw new InvalidEpubException("nav.xhtml has no links");
        }
        for (int index = 0; index < links.getLength(); index++) {
            Element link = (Element) links.item(index);
            String href = link.getAttribute("href");
            String withoutFragment = href.contains("#") ? href.substring(0, href.indexOf('#')) : href;
            if (withoutFragment.isBlank() || !files.containsKey(resolvePath("EPUB", withoutFragment))) {
                throw new InvalidEpubException("nav.xhtml link target is missing");
            }
        }
    }

    /**
     * 校验所有 XHTML 文档中的图片引用均指向包内本地文件，拒绝远程地址、脚本或越界路径。
     */
    private static void validateXhtmlImages(Map<String, byte[]> files) {
        for (Map.Entry<String, byte[]> file : files.entrySet()) {
            if (!file.getKey().endsWith(".xhtml")) {
                continue;
            }
            Document document = parseXml(file.getValue(), file.getKey());
            NodeList images = document.getElementsByTagNameNS(XHTML_NS, "img");
            int slash = file.getKey().lastIndexOf('/');
            String baseDir = slash < 0 ? "" : file.getKey().substring(0, slash);
            for (int index = 0; index < images.getLength(); index++) {
                Element image = (Element) images.item(index);
                String src = image.getAttribute("src");
                if (src.isBlank() || src.contains(":") || src.contains("\\")
                    || src.contains("\0") || src.startsWith("/")) {
                    throw new InvalidEpubException("XHTML image reference is invalid");
                }
                String resolved;
                try {
                    resolved = Path.of(baseDir).resolve(src).normalize()
                        .toString().replace('\\', '/');
                } catch (RuntimeException exception) {
                    throw new InvalidEpubException("XHTML image reference is invalid");
                }
                if (!resolved.startsWith("EPUB/") || !files.containsKey(resolved)) {
                    throw new InvalidEpubException("XHTML image target is missing");
                }
            }
        }
    }

    private static String resolvePath(String base, String href) {
        if (href.startsWith("/") || href.contains("\\") || href.contains("..")) {
            throw new InvalidEpubException("Unsafe resource path");
        }
        return Path.of(base).resolve(href).normalize().toString().replace('\\', '/');
    }

    private static boolean containsProperty(String properties, String expected) {
        for (String property : properties.split("\\s+")) {
            if (expected.equals(property)) {
                return true;
            }
        }
        return false;
    }

    private static Element firstElement(Element parent, String namespace, String localName) {
        if (parent == null) {
            return null;
        }
        NodeList nodes = parent.getElementsByTagNameNS(namespace, localName);
        return nodes.getLength() == 0 ? null : (Element) nodes.item(0);
    }

    private static byte[] required(Map<String, byte[]> files, String name) {
        byte[] data = files.get(name);
        if (data == null) {
            throw new InvalidEpubException("Required EPUB file is missing: " + name);
        }
        return data;
    }

    private static boolean isXmlFile(String name) {
        return name.endsWith(".xml") || name.endsWith(".opf")
            || name.endsWith(".xhtml") || name.endsWith(".svg");
    }

    private static Document parseXml(byte[] data, String name) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setErrorHandler(new ErrorHandler() {
                @Override
                public void warning(SAXParseException exception) {
                    // 结构校验不把 warning 视为失败。
                }

                @Override
                public void error(SAXParseException exception) throws SAXException {
                    throw exception;
                }

                @Override
                public void fatalError(SAXParseException exception) throws SAXException {
                    throw exception;
                }
            });
            return builder.parse(new InputSource(new ByteArrayInputStream(data)));
        } catch (ParserConfigurationException | SAXException | IOException exception) {
            throw new InvalidEpubException("EPUB XML is not well-formed: " + name, exception);
        }
    }

    /**
     * 生成后结构校验失败；错误消息不包含正文内容。
     */
    static final class InvalidEpubException extends RuntimeException {

        InvalidEpubException(String message) {
            super(message);
        }

        InvalidEpubException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
