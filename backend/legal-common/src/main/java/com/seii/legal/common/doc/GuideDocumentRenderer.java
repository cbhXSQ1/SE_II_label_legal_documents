package com.seii.legal.common.doc;

import com.seii.legal.common.zip.SafeZipReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * 把指南原文转换为可用于网页预览的 HTML。
 *
 * <p>不依赖指南的固定章节或字段结构：DOCX 按文档顺序保留标题层级、段落、表格、图片与基础行内样式；
 * HTML 做基础清洗；TXT/Markdown 转成段落。其他格式返回 null，由调用方降级为原件下载。</p>
 */
public final class GuideDocumentRenderer {

    private static final int MAX_HTML_LENGTH = 30_000_000;
    private static final Pattern HEADING_STYLE = Pattern.compile("(?:heading|标题)\\s*([1-6])", Pattern.CASE_INSENSITIVE);

    private GuideDocumentRenderer() {
    }

    public static String normalizeFormat(String format, String fileName) {
        String value = format == null ? "" : format.trim().toLowerCase(Locale.ROOT);
        if (value.contains("wordprocessingml")) {
            return "docx";
        }
        if (value.startsWith(".")) {
            value = value.substring(1);
        }
        if (!value.isBlank()) {
            return switch (value) {
                case "word" -> "docx";
                case "htm" -> "html";
                case "markdown" -> "md";
                case "text", "plain" -> "txt";
                default -> value;
            };
        }
        String name = fileName == null ? "" : fileName.trim().toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        return dot >= 0 && dot < name.length() - 1 ? name.substring(dot + 1) : "bin";
    }

    public static String renderHtml(byte[] content, String format, String fileName) {
        if (content == null || content.length == 0) {
            return null;
        }
        String normalized = normalizeFormat(format, fileName);
        try {
            String html = switch (normalized) {
                case "docx" -> renderDocx(content);
                case "html" -> sanitizeHtml(new String(content, StandardCharsets.UTF_8));
                case "txt", "md" -> renderText(new String(content, StandardCharsets.UTF_8));
                default -> null;
            };
            if (html == null) {
                return null;
            }
            String trimmed = html.trim();
            return trimmed.isEmpty() || trimmed.length() > MAX_HTML_LENGTH ? null : trimmed;
        } catch (Exception exception) {
            return null;
        }
    }

    /**
     * 从完整文档 HTML 截取一段适合做卡片缩略预览的安全片段：
     * 去掉图片（避免 base64 撑大列表响应），尽量在顶层块元素闭合处截断，并闭合未完成标签。
     */
    public static String excerptHtml(String html, int maxVisibleChars) {
        if (html == null || html.isBlank()) {
            return null;
        }
        int limit = Math.max(200, maxVisibleChars);
        StringBuilder out = new StringBuilder();
        StringBuilder safe = null;
        List<String> stack = new ArrayList<>();
        int visible = 0;
        int index = 0;
        int length = html.length();
        while (index < length) {
            char current = html.charAt(index);
            if (current != '<') {
                int next = html.indexOf('<', index);
                if (next < 0) {
                    next = length;
                }
                String text = html.substring(index, next);
                out.append(text);
                visible += text.length();
                index = next;
                continue;
            }
            int close = html.indexOf('>', index);
            if (close < 0) {
                break;
            }
            String tag = html.substring(index, close + 1);
            String lower = tag.toLowerCase(Locale.ROOT);
            if (lower.startsWith("<!--")) {
                int end = html.indexOf("-->", index + 4);
                index = end < 0 ? length : end + 3;
                continue;
            }
            boolean closing = lower.startsWith("</");
            boolean selfClosing = lower.endsWith("/>");
            String name = tagName(lower);
            if (name.equals("img") || name.equals("script") || name.equals("style")) {
                index = close + 1;
                continue;
            }
            if (name.isEmpty() || isVoidTag(name)) {
                if (name.equals("br")) {
                    out.append("<br/>");
                }
                index = close + 1;
                continue;
            }
            if (closing) {
                int position = stack.lastIndexOf(name);
                if (position >= 0) {
                    for (int i = stack.size() - 1; i >= position; i--) {
                        out.append("</").append(stack.remove(i)).append('>');
                    }
                }
            } else {
                out.append(tag);
                if (!selfClosing) {
                    stack.add(name);
                }
            }
            index = close + 1;
            if (stack.isEmpty() && isBlockTag(name) && visible > 0) {
                safe = new StringBuilder(out);
                if (visible >= limit) {
                    break;
                }
            }
            if (visible > limit * 3 || out.length() > limit * 10) {
                break;
            }
        }
        if (safe != null && safe.length() > 0) {
            return safe.toString();
        }
        while (!stack.isEmpty()) {
            out.append("</").append(stack.remove(stack.size() - 1)).append('>');
        }
        return out.length() == 0 ? null : out.toString();
    }

    private static String tagName(String lowerTag) {
        int start = lowerTag.startsWith("</") ? 2 : 1;
        int end = start;
        while (end < lowerTag.length()) {
            char ch = lowerTag.charAt(end);
            if (!Character.isLetterOrDigit(ch) && ch != '-' && ch != '_') {
                break;
            }
            end++;
        }
        return start < end ? lowerTag.substring(start, end) : "";
    }

    private static boolean isVoidTag(String name) {
        return switch (name) {
            case "br", "hr", "img", "meta", "link", "input", "col", "source" -> true;
            default -> false;
        };
    }

    private static boolean isBlockTag(String name) {
        return switch (name) {
            case "h1", "h2", "h3", "h4", "h5", "h6", "p", "table", "ul", "ol", "blockquote", "div", "pre" -> true;
            default -> false;
        };
    }

    /** 将指南 HTML 粗略转为纯文本，供 AI 上下文使用。 */
    public static String htmlToText(String html) {
        if (html == null || html.isBlank()) {
            return "";
        }
        String text = html
                .replaceAll("(?is)<(script|style)[^>]*>.*?</\\1>", "")
                .replaceAll("(?i)</(p|h[1-6]|tr|table|div|li)>", "\n")
                .replaceAll("(?i)</t[dh]>", " | ")
                .replaceAll("(?s)<[^>]+>", "")
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'");
        return text.replaceAll("[ \\t]+", " ").replaceAll("\\n{3,}", "\n\n").trim();
    }

    private static String renderDocx(byte[] content) throws Exception {
        Map<String, byte[]> entries = SafeZipReader.readAll(content);
        byte[] documentXml = entries.get("word/document.xml");
        if (documentXml == null) {
            return null;
        }
        Map<String, String> relationships = parseRelationships(entries.get("word/_rels/document.xml.rels"));
        Map<String, String> styles = parseStyles(entries.get("word/styles.xml"));
        Document document = parseXml(documentXml);
        NodeList bodies = document.getElementsByTagName("w:body");
        if (bodies.getLength() == 0) {
            return null;
        }
        StringBuilder html = new StringBuilder();
        renderBlocks((Element) bodies.item(0), html, entries, relationships, styles);
        return html.toString();
    }

    private static void renderBlocks(
            Element container,
            StringBuilder html,
            Map<String, byte[]> entries,
            Map<String, String> relationships,
            Map<String, String> styles) {
        if (container == null) {
            return;
        }
        for (Element child : childElements(container)) {
            String tag = nameOf(child);
            switch (tag) {
                case "w:p" -> renderParagraph(child, html, entries, relationships, styles);
                case "w:tbl" -> renderTable(child, html, entries, relationships, styles);
                case "w:sdt", "w:sdtContent", "w:customXml", "w:ins" ->
                        renderBlocks(child, html, entries, relationships, styles);
                default -> {
                    // 页眉页脚、节属性等不属于正文内容
                }
            }
        }
    }

    private static void renderParagraph(
            Element paragraph,
            StringBuilder html,
            Map<String, byte[]> entries,
            Map<String, String> relationships,
            Map<String, String> styles) {
        String tag = "p";
        String align = "";
        for (Element child : childElements(paragraph)) {
            if (!"w:pPr".equals(nameOf(child))) {
                continue;
            }
            for (Element property : childElements(child)) {
                String name = nameOf(property);
                if ("w:pStyle".equals(name)) {
                    String styleId = attribute(property, "w:val");
                    int level = headingLevel(styles.get(styleId));
                    if (level > 0) {
                        tag = "h" + level;
                    }
                } else if ("w:jc".equals(name)) {
                    String value = attribute(property, "w:val");
                    if ("center".equals(value)) {
                        align = " style=\"text-align:center\"";
                    } else if ("right".equals(value)) {
                        align = " style=\"text-align:right\"";
                    }
                }
            }
        }
        StringBuilder inner = new StringBuilder();
        renderInlineChildren(paragraph, inner, entries, relationships, styles);
        if (inner.length() == 0) {
            return;
        }
        html.append('<').append(tag).append(align).append('>')
                .append(inner)
                .append("</").append(tag).append('>');
    }

    private static void renderInlineChildren(
            Element parent,
            StringBuilder out,
            Map<String, byte[]> entries,
            Map<String, String> relationships,
            Map<String, String> styles) {
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node.getNodeType() == Node.TEXT_NODE) {
                continue;
            }
            if (node.getNodeType() != Node.ELEMENT_NODE) {
                continue;
            }
            Element element = (Element) node;
            String tag = nameOf(element);
            switch (tag) {
                case "w:pPr", "w:rPr", "w:instrText", "w:delText" -> {
                    // 非正文控制节点
                }
                case "w:r" -> renderRun(element, out, entries, relationships);
                case "w:t", "m:t" -> out.append(escape(element.getTextContent()));
                case "w:br", "w:cr" -> out.append("<br/>");
                case "w:tab" -> out.append(" ");
                case "w:noBreakHyphen" -> out.append("-");
                case "w:softHyphen" -> {
                }
                case "w:drawing", "w:pict", "w:object" -> renderImages(element, out, entries, relationships);
                case "mc:Fallback" -> {
                    // AlternateContent 优先取 Choice，回退内容避免重复渲染
                }
                default -> renderInlineChildren(element, out, entries, relationships, styles);
            }
        }
    }

    private static void renderRun(
            Element run,
            StringBuilder out,
            Map<String, byte[]> entries,
            Map<String, String> relationships) {
        boolean bold = false;
        boolean italic = false;
        boolean underline = false;
        boolean strike = false;
        String vertical = "";
        for (Element child : childElements(run)) {
            if (!"w:rPr".equals(nameOf(child))) {
                continue;
            }
            for (Element property : childElements(child)) {
                String name = nameOf(property);
                switch (name) {
                    case "w:b", "w:bCs" -> bold = toggleProperty(property, true);
                    case "w:i", "w:iCs" -> italic = toggleProperty(property, true);
                    case "w:u" -> {
                        String value = attribute(property, "w:val");
                        underline = value == null || !"none".equalsIgnoreCase(value);
                    }
                    case "w:strike", "w:dstrike" -> strike = toggleProperty(property, true);
                    case "w:vertAlign" -> {
                        String value = attribute(property, "w:val");
                        if ("superscript".equalsIgnoreCase(value) || "subscript".equalsIgnoreCase(value)) {
                            vertical = value.toLowerCase(Locale.ROOT);
                        }
                    }
                    default -> {
                    }
                }
            }
        }
        StringBuilder inner = new StringBuilder();
        for (Node node = run.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node.getNodeType() != Node.ELEMENT_NODE) {
                continue;
            }
            Element element = (Element) node;
            String tag = nameOf(element);
            switch (tag) {
                case "w:rPr" -> {
                }
                case "w:t", "m:t" -> inner.append(escape(element.getTextContent()));
                case "w:br", "w:cr" -> inner.append("<br/>");
                case "w:tab" -> inner.append(" ");
                case "w:noBreakHyphen" -> inner.append("-");
                case "w:softHyphen" -> {
                }
                case "w:drawing", "w:pict", "w:object" -> renderImages(element, inner, entries, relationships);
                default -> {
                    if (tag.endsWith(":t")) {
                        inner.append(escape(element.getTextContent()));
                    }
                }
            }
        }
        if (inner.length() == 0) {
            return;
        }
        String styled = inner.toString();
        if (strike) {
            styled = "<s>" + styled + "</s>";
        }
        if (underline) {
            styled = "<u>" + styled + "</u>";
        }
        if (italic) {
            styled = "<em>" + styled + "</em>";
        }
        if (bold) {
            styled = "<strong>" + styled + "</strong>";
        }
        if ("superscript".equals(vertical)) {
            styled = "<sup>" + styled + "</sup>";
        } else if ("subscript".equals(vertical)) {
            styled = "<sub>" + styled + "</sub>";
        }
        out.append(styled);
    }

    private static void renderImages(
            Element container,
            StringBuilder out,
            Map<String, byte[]> entries,
            Map<String, String> relationships) {
        for (Element element : descendants(container)) {
            String tag = nameOf(element);
            if (!tag.endsWith("blip") && !tag.endsWith("imagedata")) {
                continue;
            }
            String relId = attribute(element, "r:embed");
            if (relId == null || relId.isBlank()) {
                relId = attribute(element, "r:id");
            }
            if (relId == null || relId.isBlank()) {
                relId = attribute(element, "r:link");
            }
            if (relId == null || relId.isBlank()) {
                continue;
            }
            String target = relationships.get(relId);
            if (target == null || target.isBlank()) {
                continue;
            }
            String path = resolveTargetPath(target);
            byte[] image = entries.get(path);
            if (image == null || image.length == 0 || image.length > 8 * 1024 * 1024) {
                continue;
            }
            String mime = imageMimeType(path);
            if (mime == null) {
                continue;
            }
            String dataUrl = "data:" + mime + ";base64,"
                    + Base64.getEncoder().encodeToString(image);
            out.append("<img src=\"").append(dataUrl)
                    .append("\" alt=\"").append(escape(altText(container))).append("\"");
            int[] size = imageSize(container);
            if (size != null && size[0] > 0 && size[1] > 0) {
                out.append(" width=\"").append(size[0]).append("\" height=\"").append(size[1]).append("\"");
            }
            out.append("/>");
        }
    }

    private static String altText(Element container) {
        for (Element element : descendants(container)) {
            String tag = nameOf(element);
            if (tag.endsWith("docPr") || tag.endsWith("cNvPr")) {
                String descr = attribute(element, "descr");
                if (descr != null && !descr.isBlank()) {
                    return descr;
                }
                String name = attribute(element, "name");
                if (name != null && !name.isBlank()) {
                    return name;
                }
            }
        }
        return "";
    }

    private static int[] imageSize(Element container) {
        for (Element element : descendants(container)) {
            if (!nameOf(element).endsWith("extent")) {
                continue;
            }
            try {
                int width = (int) Math.round(Double.parseDouble(attribute(element, "cx")) / 9525.0);
                int height = (int) Math.round(Double.parseDouble(attribute(element, "cy")) / 9525.0);
                if (width > 0 && height > 0) {
                    return new int[]{Math.min(width, 760), Math.min(height, 1200)};
                }
            } catch (RuntimeException ignored) {
                return null;
            }
        }
        return null;
    }

    private static void renderTable(
            Element table,
            StringBuilder html,
            Map<String, byte[]> entries,
            Map<String, String> relationships,
            Map<String, String> styles) {
        html.append("<table><tbody>");
        int rowIndex = 0;
        for (Element row : childElements(table)) {
            if (!"w:tr".equals(nameOf(row))) {
                continue;
            }
            html.append("<tr>");
            String cellTag = rowIndex == 0 && hasDescendant(row, "w:tblHeader") ? "th" : "td";
            for (Element cell : childElements(row)) {
                if (!"w:tc".equals(nameOf(cell))) {
                    continue;
                }
                int colspan = 1;
                boolean mergedContinuation = false;
                for (Element child : childElements(cell)) {
                    if (!"w:tcPr".equals(nameOf(child))) {
                        continue;
                    }
                    for (Element property : childElements(child)) {
                        String name = nameOf(property);
                        if ("w:gridSpan".equals(name)) {
                            try {
                                colspan = Math.max(1, Integer.parseInt(attribute(property, "w:val")));
                            } catch (RuntimeException ignored) {
                                colspan = 1;
                            }
                        } else if ("w:vMerge".equals(name)) {
                            String value = attribute(property, "w:val");
                            mergedContinuation = value == null || value.isBlank();
                        }
                    }
                }
                if (mergedContinuation) {
                    continue;
                }
                html.append('<').append(cellTag);
                if (colspan > 1) {
                    html.append(" colspan=\"").append(colspan).append('"');
                }
                html.append('>');
                StringBuilder cellHtml = new StringBuilder();
                renderBlocks(cell, cellHtml, entries, relationships, styles);
                html.append(cellHtml).append("</").append(cellTag).append('>');
            }
            html.append("</tr>");
            rowIndex++;
        }
        html.append("</tbody></table>");
    }

    private static Map<String, String> parseRelationships(byte[] bytes) {
        Map<String, String> result = new LinkedHashMap<>();
        if (bytes == null) {
            return result;
        }
        try {
            Document document = parseXml(bytes);
            NodeList list = document.getElementsByTagName("Relationship");
            for (int i = 0; i < list.getLength(); i++) {
                Element item = (Element) list.item(i);
                String id = attribute(item, "Id");
                String target = attribute(item, "Target");
                String type = attribute(item, "Type");
                if (id != null && target != null && (type == null || !type.toLowerCase(Locale.ROOT).contains("hyperlink"))) {
                    result.put(id, target);
                }
            }
        } catch (Exception ignored) {
            // 关系缺失时只影响图片展示，不影响正文
        }
        return result;
    }

    private static Map<String, String> parseStyles(byte[] bytes) {
        Map<String, String> result = new LinkedHashMap<>();
        if (bytes == null) {
            return result;
        }
        try {
            Document document = parseXml(bytes);
            NodeList list = document.getElementsByTagName("w:style");
            for (int i = 0; i < list.getLength(); i++) {
                Element style = (Element) list.item(i);
                String id = attribute(style, "w:styleId");
                if (id == null) {
                    continue;
                }
                for (Element child : childElements(style)) {
                    if ("w:name".equals(nameOf(child))) {
                        String name = attribute(child, "w:val");
                        if (name != null) {
                            result.put(id, name);
                        }
                        break;
                    }
                }
            }
        } catch (Exception ignored) {
            // 样式解析失败时按普通段落渲染
        }
        return result;
    }

    private static int headingLevel(String styleName) {
        if (styleName == null || styleName.isBlank()) {
            return 0;
        }
        Matcher matcher = HEADING_STYLE.matcher(styleName);
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : 0;
    }

    private static String resolveTargetPath(String target) {
        String value = target.replace('\\', '/').trim();
        if (value.startsWith("/")) {
            value = value.substring(1);
        } else if (!value.startsWith("word/")) {
            value = "word/" + value;
        }
        List<String> parts = new ArrayList<>();
        for (String part : value.split("/")) {
            if (part.isEmpty() || ".".equals(part)) {
                continue;
            }
            if ("..".equals(part)) {
                if (!parts.isEmpty()) {
                    parts.remove(parts.size() - 1);
                }
            } else {
                parts.add(part);
            }
        }
        return String.join("/", parts);
    }

    private static String imageMimeType(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".gif")) return "image/gif";
        if (lower.endsWith(".bmp")) return "image/bmp";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".svg")) return "image/svg+xml";
        if (lower.endsWith(".emf")) return "image/x-emf";
        if (lower.endsWith(".wmf")) return "image/x-wmf";
        return null;
    }

    private static boolean toggleProperty(Element element, boolean defaultValue) {
        String value = attribute(element, "w:val");
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        return !("0".equals(value) || "false".equalsIgnoreCase(value) || "off".equalsIgnoreCase(value));
    }

    private static boolean hasDescendant(Element element, String tagName) {
        NodeList list = element.getElementsByTagName(tagName);
        return list.getLength() > 0;
    }

    private static List<Element> childElements(Element parent) {
        List<Element> result = new ArrayList<>();
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node.getNodeType() == Node.ELEMENT_NODE) {
                result.add((Element) node);
            }
        }
        return result;
    }

    private static List<Element> descendants(Element root) {
        List<Element> result = new ArrayList<>();
        collectDescendants(root, result);
        return result;
    }

    private static void collectDescendants(Element element, List<Element> result) {
        for (Node node = element.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node.getNodeType() == Node.ELEMENT_NODE) {
                Element child = (Element) node;
                result.add(child);
                if (!"w:rPr".equals(nameOf(child))) {
                    collectDescendants(child, result);
                }
            }
        }
    }

    private static String nameOf(Element element) {
        String name = element.getTagName();
        int colon = name.indexOf(':');
        return colon >= 0 ? name : name;
    }

    private static String attribute(Element element, String name) {
        if (element.hasAttribute(name)) {
            return element.getAttribute(name);
        }
        String local = name.contains(":") ? name.substring(name.indexOf(':') + 1) : name;
        NamedNodeMap attributes = element.getAttributes();
        for (int i = 0; i < attributes.getLength(); i++) {
            Node attr = attributes.item(i);
            String attrName = attr.getNodeName();
            if (attrName.equals(name) || attrName.endsWith(":" + local)) {
                return attr.getNodeValue();
            }
        }
        return null;
    }

    private static Document parseXml(byte[] xml) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(false);
        factory.setExpandEntityReferences(false);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        return factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml));
    }

    private static String renderText(String text) {
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        StringBuilder html = new StringBuilder();
        StringBuilder paragraph = new StringBuilder();
        for (String rawLine : normalized.split("\n", -1)) {
            String line = rawLine.trim();
            if (line.isEmpty()) {
                flushParagraph(html, paragraph);
                continue;
            }
            if (line.startsWith("#")) {
                flushParagraph(html, paragraph);
                int level = 0;
                while (level < line.length() && level < 6 && line.charAt(level) == '#') {
                    level++;
                }
                String content = line.substring(level).trim();
                if (!content.isEmpty()) {
                    html.append("<h").append(level).append('>').append(escape(content)).append("</h").append(level).append('>');
                }
                continue;
            }
            if (paragraph.length() > 0) {
                paragraph.append("<br/>");
            }
            paragraph.append(escape(line));
        }
        flushParagraph(html, paragraph);
        return html.toString();
    }

    private static void flushParagraph(StringBuilder html, StringBuilder paragraph) {
        if (paragraph.length() > 0) {
            html.append("<p>").append(paragraph).append("</p>");
            paragraph.setLength(0);
        }
    }

    private static String sanitizeHtml(String html) {
        String cleaned = html
                .replaceAll("(?is)<script[^>]*>.*?</script>", "")
                .replaceAll("(?is)<script[^>]*/?>", "")
                .replaceAll("(?is)<iframe[^>]*>.*?</iframe>", "")
                .replaceAll("(?is)<object[^>]*>.*?</object>", "")
                .replaceAll("(?is)<embed[^>]*/?>", "")
                .replaceAll("(?is)<link[^>]*/?>", "")
                .replaceAll("(?is)<meta[^>]*/?>", "")
                .replaceAll("(?is)\\son[a-z]+\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)", "")
                .replaceAll("(?i)javascript:", "");
        return cleaned;
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
