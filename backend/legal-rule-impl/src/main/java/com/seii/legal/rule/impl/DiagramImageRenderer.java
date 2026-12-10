package com.seii.legal.rule.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.imageio.ImageIO;

/**
 * 把前端保存的图示布局渲染成可下载的 SVG / PNG / JPG。
 * 不引入额外依赖：SVG 手写，PNG/JPG 使用 JDK 自带 Java2D。
 */
final class DiagramImageRenderer {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Font LABEL_FONT = new Font(Font.SANS_SERIF, Font.PLAIN, 13);
    private static final Font ID_FONT = new Font(Font.SANS_SERIF, Font.BOLD, 12);
    private static final Color BACKGROUND = new Color(0xF8, 0xFA, 0xFC);
    private static final Color PROPOSITION_FILL = new Color(0xE6, 0xF0, 0xFA);
    private static final Color RELATION_FILL = new Color(0xEE, 0xF7, 0xED);
    private static final Color BORDER = new Color(0x1B, 0x36, 0x5D);
    private static final Color RELATION_BORDER = new Color(0x2E, 0x7D, 0x32);

    private DiagramImageRenderer() {
    }

    static String toSvg(String layout, List<String> nodes, List<String> edges, String title) {
        Model model = model(layout, nodes, edges);
        StringBuilder svg = new StringBuilder();
        svg.append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"")
                .append(model.width).append("\" height=\"").append(model.height)
                .append("\" viewBox=\"0 0 ").append(model.width).append(' ')
                .append(model.height).append("\">");
        svg.append("<rect width=\"100%\" height=\"100%\" fill=\"#f8fafc\"/>");
        if (!title.isBlank()) {
            svg.append("<text x=\"20\" y=\"28\" font-size=\"15\" fill=\"#1b365d\" font-family=\"sans-serif\">")
                    .append(escape(title)).append("</text>");
        }
        for (Edge edge : model.edges) {
            svg.append("<line x1=\"").append(edge.x1).append("\" y1=\"").append(edge.y1)
                    .append("\" x2=\"").append(edge.x2).append("\" y2=\"").append(edge.y2)
                    .append("\" stroke=\"#1b365d\" stroke-width=\"1.5\"/>");
        }
        for (Node node : model.nodes) {
            if (node.relation) {
                int r = 26;
                svg.append("<circle cx=\"").append(node.x).append("\" cy=\"").append(node.y)
                        .append("\" r=\"").append(r).append("\" fill=\"#eef7ed\" stroke=\"#2e7d32\"/>");
                svg.append("<text x=\"").append(node.x).append("\" y=\"").append(node.y + 4)
                        .append("\" text-anchor=\"middle\" font-size=\"12\" fill=\"#2e7d32\" font-family=\"sans-serif\">")
                        .append(escape(node.label)).append("</text>");
            } else {
                int w = 112;
                int h = 44;
                int x = node.x - w / 2;
                int y = node.y - h / 2;
                svg.append("<rect x=\"").append(x).append("\" y=\"").append(y)
                        .append("\" width=\"").append(w).append("\" height=\"").append(h)
                        .append("\" rx=\"6\" fill=\"#e6f0fa\" stroke=\"#1b365d\"/>");
                svg.append("<text x=\"").append(node.x).append("\" y=\"").append(node.y - 2)
                        .append("\" text-anchor=\"middle\" font-size=\"12\" fill=\"#1b365d\" font-family=\"sans-serif\">")
                        .append(escape(node.id)).append("</text>");
                if (!node.label.isBlank()) {
                    svg.append("<text x=\"").append(node.x).append("\" y=\"").append(node.y + 14)
                            .append("\" text-anchor=\"middle\" font-size=\"11\" fill=\"#1b365d\" font-family=\"sans-serif\">")
                            .append(escape(node.label)).append("</text>");
                }
            }
        }
        svg.append("</svg>");
        return svg.toString();
    }

    static byte[] toPng(String layout, List<String> nodes, List<String> edges, String title) {
        return toRaster(layout, nodes, edges, title, "png");
    }

    static byte[] toJpg(String layout, List<String> nodes, List<String> edges, String title) {
        return toRaster(layout, nodes, edges, title, "jpg");
    }

    private static byte[] toRaster(
            String layout, List<String> nodes, List<String> edges, String title, String format) {
        Model model = model(layout, nodes, edges);
        BufferedImage image = new BufferedImage(
                model.width, model.height,
                "jpg".equals(format) ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            graphics.setColor(BACKGROUND);
            graphics.fillRect(0, 0, model.width, model.height);
            if (!title.isBlank()) {
                graphics.setColor(BORDER);
                graphics.setFont(LABEL_FONT.deriveFont(Font.BOLD, 15f));
                graphics.drawString(title, 20, 28);
            }
            graphics.setStroke(new BasicStroke(1.5f));
            for (Edge edge : model.edges) {
                graphics.setColor(BORDER);
                graphics.drawLine(edge.x1, edge.y1, edge.x2, edge.y2);
            }
            for (Node node : model.nodes) {
                if (node.relation) {
                    graphics.setColor(RELATION_FILL);
                    graphics.fillOval(node.x - 26, node.y - 26, 52, 52);
                    graphics.setColor(RELATION_BORDER);
                    graphics.drawOval(node.x - 26, node.y - 26, 52, 52);
                    graphics.setFont(ID_FONT);
                    drawCentered(graphics, node.label, node.x, node.y + 4);
                } else {
                    graphics.setColor(PROPOSITION_FILL);
                    graphics.fillRoundRect(node.x - 56, node.y - 22, 112, 44, 10, 10);
                    graphics.setColor(BORDER);
                    graphics.drawRoundRect(node.x - 56, node.y - 22, 112, 44, 10, 10);
                    graphics.setFont(ID_FONT);
                    drawCentered(graphics, node.id, node.x, node.y - 2);
                    if (!node.label.isBlank()) {
                        graphics.setFont(LABEL_FONT.deriveFont(11f));
                        drawCentered(graphics, node.label, node.x, node.y + 14);
                    }
                }
            }
        } finally {
            graphics.dispose();
        }
        try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            ImageIO.write(image, format, output);
            return output.toByteArray();
        } catch (IOException exception) {
            return new byte[0];
        }
    }

    private static void drawCentered(Graphics2D graphics, String text, int x, int y) {
        int width = graphics.getFontMetrics().stringWidth(text);
        graphics.drawString(text, x - width / 2, y);
    }

    private static Model model(String layout, List<String> nodes, List<String> edges) {
        List<Node> parsedNodes = new ArrayList<>();
        List<Edge> parsedEdges = new ArrayList<>();
        try {
            JsonNode root = layout == null || layout.isBlank()
                    ? null : MAPPER.readTree(layout);
            if (root != null && root.isArray() && root.size() > 0) {
                root = root.get(0);
            }
            if (root != null && root.isObject()) {
                JsonNode nodeArray = root.path("nodes");
                if (nodeArray.isArray()) {
                    for (JsonNode item : nodeArray) {
                        parsedNodes.add(new Node(
                                text(item, "id"), text(item, "type"),
                                number(item, "x", 80), number(item, "y", 80), false));
                    }
                }
                JsonNode relArray = root.path("relNodes");
                if (relArray.isArray()) {
                    for (JsonNode item : relArray) {
                        String label = text(item, "id");
                        if (label.isBlank()) {
                            label = text(item, "kind");
                        }
                        parsedNodes.add(new Node(
                                text(item, "id"), label,
                                number(item, "x", 80), number(item, "y", 80), true));
                    }
                }
                JsonNode edgeArray = root.path("edges");
                if (edgeArray.isArray()) {
                    for (JsonNode item : edgeArray) {
                        Node from = find(parsedNodes, text(item, "from"));
                        Node to = find(parsedNodes, text(item, "to"));
                        if (from != null && to != null) {
                            parsedEdges.add(new Edge(from.x, from.y, to.x, to.y));
                        }
                    }
                }
            }
        } catch (IOException ignored) {
            parsedNodes.clear();
            parsedEdges.clear();
        }
        if (parsedNodes.isEmpty() && nodes != null) {
            int index = 0;
            for (String raw : nodes) {
                if (raw == null || raw.isBlank()) {
                    continue;
                }
                String value = raw.trim();
                String id = value;
                String type = "";
                int bar = value.indexOf('|');
                if (bar >= 0) {
                    id = value.substring(0, bar).trim();
                    type = value.substring(bar + 1).trim();
                }
                int x = 100 + (index % 3) * 200;
                int y = 100 + (index / 3) * 120;
                parsedNodes.add(new Node(id, type, x, y, false));
                index++;
            }
        }
        if (parsedEdges.isEmpty() && edges != null) {
            for (String raw : edges) {
                if (raw == null || raw.isBlank()) {
                    continue;
                }
                String value = raw.trim();
                int arrow = value.indexOf("->");
                if (arrow <= 0) {
                    continue;
                }
                Node from = find(parsedNodes, value.substring(0, arrow).trim());
                Node to = find(parsedNodes, value.substring(arrow + 2).trim());
                if (from != null && to != null) {
                    parsedEdges.add(new Edge(from.x, from.y, to.x, to.y));
                }
            }
        }
        int maxX = 320;
        int maxY = 180;
        for (Node node : parsedNodes) {
            maxX = Math.max(maxX, node.x + 80);
            maxY = Math.max(maxY, node.y + 60);
        }
        return new Model(Math.max(480, maxX), Math.max(240, maxY), parsedNodes, parsedEdges);
    }

    private static Node find(List<Node> nodes, String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        return nodes.stream().filter(node -> id.equals(node.id)).findFirst().orElse(null);
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isMissingNode() || value.isNull() ? "" : value.asText("");
    }

    private static int number(JsonNode node, String field, int fallback) {
        JsonNode value = node.path(field);
        return value.isNumber() ? value.asInt() : fallback;
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    static String extension(String format) {
        String value = format == null ? "" : format.trim().toUpperCase(Locale.ROOT);
        return switch (value) {
            case "JPG", "JPEG" -> "jpg";
            case "SVG" -> "svg";
            default -> "png";
        };
    }

    private record Node(String id, String label, int x, int y, boolean relation) {
    }

    private record Edge(int x1, int y1, int x2, int y2) {
    }

    private record Model(int width, int height, List<Node> nodes, List<Edge> edges) {
    }
}
