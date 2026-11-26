package com.rsswidget.ng;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;
import org.xmlpull.v1.XmlSerializer;

final class FeedXml {
    record ParsedFeed(String title, List<Store.Post> posts) {}
    private static final Pattern HTML_IMAGE = Pattern.compile(
            "<img\\b[^>]*?\\ssrc\\s*=\\s*(?:\"([^\"]+)\"|'([^']+)'|([^\\s>]+))", Pattern.CASE_INSENSITIVE);
    private static final DateTimeFormatter[] DATES = {
            DateTimeFormatter.ISO_DATE_TIME, DateTimeFormatter.RFC_1123_DATE_TIME,
            DateTimeFormatter.ofPattern("EEE, d MMM uuuu HH:mm:ss z", Locale.US),
            DateTimeFormatter.ofPattern("d MMM uuuu HH:mm:ss z", Locale.US)
    };

    static List<Store.Feed> importOpml(InputStream input) throws Exception {
        Element root = root(input);
        Element body = child(root, "body");
        if (!name(root).equals("opml") || body == null) throw new IllegalArgumentException("Invalid OPML file");
        Map<String, Store.Feed> feeds = new LinkedHashMap<>();
        NodeList outlines = body.getElementsByTagName("outline");
        for (int i = 0; i < outlines.getLength(); i++) {
            Element outline = (Element) outlines.item(i);
            String raw = outline.getAttribute("xmlUrl");
            if (raw.isBlank()) continue;
            String url = webUrl(raw, "");
            if (url.isEmpty()) throw new IllegalArgumentException("OPML contains an invalid feed URL");
            feeds.putIfAbsent(url, new Store.Feed(url, limit(first(outline.getAttribute("title"),
                    outline.getAttribute("text")), 250)));
            if (feeds.size() > Store.MAX_FEEDS) throw new IllegalArgumentException("OPML exceeds 100 feeds");
        }
        return new ArrayList<>(feeds.values());
    }

    static void exportOpml(OutputStream output, List<Store.Feed> feeds) throws Exception {
        XmlSerializer xml = XmlPullParserFactory.newInstance().newSerializer();
        xml.setOutput(output, "UTF-8");
        xml.startDocument("UTF-8", true);
        xml.startTag(null, "opml").attribute(null, "version", "2.0");
        xml.startTag(null, "head").startTag(null, "title").text("RSS Widget NG").endTag(null, "title").endTag(null, "head");
        xml.startTag(null, "body");
        for (Store.Feed feed : feeds) {
            String title = exportTitle(feed, "");
            xml.startTag(null, "outline").attribute(null, "type", "rss").attribute(null, "text", title)
                    .attribute(null, "title", title).attribute(null, "xmlUrl", feed.url()).endTag(null, "outline");
        }
        xml.endTag(null, "body").endTag(null, "opml");
        xml.endDocument();
    }

    static String exportTitle(Store.Feed feed, String publisherTitle) {
        if (isFeedName(feed.title())) return feed.title().strip();
        if (isFeedName(publisherTitle)) return publisherTitle.strip();
        String host = URI.create(feed.url()).getHost();
        if (host == null) return feed.url();
        return host.startsWith("www.") ? host.substring(4) : host;
    }

    private static boolean isFeedName(String title) {
        return !title.isBlank() && webUrl(title, "").isEmpty();
    }

    static ParsedFeed parse(InputStream input, Store.Feed feed, String base, UnaryOperator<String> htmlToText) throws Exception {
        Element root = root(input);
        Element channel = child(root, "channel");
        boolean atom = name(root).equals("feed");
        boolean rdf = name(root).equals("RDF");
        if (!atom && !rdf && (!name(root).equals("rss") || channel == null)) {
            throw new IllegalArgumentException("Unsupported feed format");
        }
        Element source = atom || channel == null ? root : channel;
        String titleFromFeed = limit(plain(text(source, "title"), htmlToText), 250);
        String provider = first(titleFromFeed, feed.title(), feed.url());
        Element entries = atom || rdf ? root : channel;
        Map<String, Store.Post> posts = new LinkedHashMap<>();
        for (Node node = entries.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (!(node instanceof Element item) || !name(item).equals(atom ? "entry" : "item")) continue;
            String url = link(item, base, atom);
            if (url.isEmpty()) continue;
            String summary = first(text(item, "summary"), text(item, "description"),
                    text(item, "encoded"), text(item, "content"));
            String image = image(item, base, summary, htmlToText);
            String title = limit(first(plain(text(item, "title"), htmlToText), url), 250);
            long date = date(first(text(item, "published"), text(item, "pubDate"),
                    text(item, "date"), text(item, "updated")));
            posts.putIfAbsent(url, new Store.Post(title, url, provider, limit(plain(summary, htmlToText), Store.MAX_SUMMARY), date, image));
        }
        return new ParsedFeed(titleFromFeed, new ArrayList<>(posts.values()));
    }

    private static Element root(InputStream input) throws Exception {
        var document = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
        XmlPullParser parser = XmlPullParserFactory.newInstance().newPullParser();
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true);
        if (parser.getFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL)) {
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false);
        }
        parser.setInput(input, null);
        Node parent = document;
        int elements = 0;
        for (int event = parser.nextToken(); event != XmlPullParser.END_DOCUMENT; event = parser.nextToken()) {
            switch (event) {
                case XmlPullParser.DOCDECL -> throw new IllegalArgumentException("XML document types are unsupported");
                case XmlPullParser.START_TAG -> {
                    if (++elements > 25000 || parser.getDepth() > 64) {
                        throw new IllegalArgumentException("XML exceeds the structural limit");
                    }
                    Element element = document.createElementNS(parser.getNamespace(), parser.getName());
                    for (int i = 0; i < parser.getAttributeCount(); i++) {
                        element.setAttributeNS(parser.getAttributeNamespace(i),
                                parser.getAttributeName(i), parser.getAttributeValue(i));
                    }
                    parent.appendChild(element);
                    parent = element;
                }
                case XmlPullParser.END_TAG -> parent = parent.getParentNode();
                case XmlPullParser.TEXT, XmlPullParser.CDSECT, XmlPullParser.ENTITY_REF -> {
                    if (parent != document && parser.getText() != null) {
                        parent.appendChild(document.createTextNode(parser.getText()));
                    }
                }
                default -> {}
            }
        }
        if (document.getDocumentElement() == null) throw new IllegalArgumentException("Empty XML");
        return document.getDocumentElement();
    }

    private static String link(Element item, String base, boolean atom) {
        for (Node node = item.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (!(node instanceof Element link) || !name(link).equals("link")) continue;
            if (!atom) {
                String url = webUrl(link.getTextContent(), base);
                if (!url.isEmpty()) return url;
                continue;
            }
            String rel = link.getAttribute("rel");
            if (rel.isEmpty() || rel.equals("alternate")) {
                String url = webUrl(link.getAttribute("href"), base);
                if (!url.isEmpty()) return url;
            }
        }
        Element guid = child(item, "guid");
        return !atom && guid != null && !guid.getAttribute("isPermaLink").equalsIgnoreCase("false")
                ? webUrl(guid.getTextContent(), "") : "";
    }

    private static String image(Element item, String base, String html, UnaryOperator<String> htmlToText) {
        for (String tag : List.of("thumbnail", "content", "enclosure", "link")) {
            NodeList elements = item.getElementsByTagNameNS("*", tag);
            for (int i = 0; i < elements.getLength(); i++) {
                Element element = (Element) elements.item(i);
                if (tag.equals("link") && !element.getAttribute("rel").equals("enclosure")) continue;
                String type = element.getAttribute("type");
                if (tag.equals("thumbnail") || type.startsWith("image/") || element.getAttribute("medium").equals("image")) {
                    String url = webUrl(first(element.getAttribute("url"), element.getAttribute("href")), base);
                    if (!url.isEmpty()) return url;
                }
            }
        }
        Matcher match = HTML_IMAGE.matcher(html);
        if (match.find()) {
            for (int group = 1; group <= 3; group++) {
                if (match.group(group) != null) return webUrl(plain(match.group(group), htmlToText), base);
            }
        }
        return "";
    }

    static String webUrl(String value, String base) {
        String clean = value.trim();
        if (clean.isEmpty() || clean.length() > 2048) return "";
        try {
            URI url = URI.create(clean);
            if (!base.isEmpty()) url = URI.create(base).resolve(url);
            String scheme = url.getScheme();
            if (url.getHost() != null && url.getUserInfo() == null
                    && ("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))) {
                return url.toASCIIString();
            }
        } catch (IllegalArgumentException ignored) {
        }
        return "";
    }

    static String limit(String value, int length) {
        int count = value.codePointCount(0, value.length());
        return count <= length ? value : value.substring(0, value.offsetByCodePoints(0, length));
    }

    private static long date(String value) {
        for (DateTimeFormatter format : DATES) {
            try {
                return ZonedDateTime.parse(value, format).toInstant().toEpochMilli();
            } catch (DateTimeParseException ignored) {
            }
        }
        try {
            return Instant.parse(value).toEpochMilli();
        } catch (DateTimeParseException ignored) {
            return 0;
        }
    }

    private static String plain(String html, UnaryOperator<String> htmlToText) {
        return htmlToText.apply(html).replaceAll("\\s+", " ").trim();
    }

    private static String name(Node node) {
        return node.getLocalName() == null ? node.getNodeName() : node.getLocalName();
    }

    private static Element child(Element parent, String tag) {
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element && name(node).equals(tag)) return element;
        }
        return null;
    }

    private static String text(Element parent, String tag) {
        Element element = child(parent, tag);
        return element == null ? "" : element.getTextContent().trim();
    }

    private static String first(String... values) {
        for (String value : values) if (!value.isBlank()) return value;
        return "";
    }
}

