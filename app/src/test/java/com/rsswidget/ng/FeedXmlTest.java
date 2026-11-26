package com.rsswidget.ng;

import org.junit.Test;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.function.UnaryOperator;
import static org.junit.Assert.*;

public class FeedXmlTest {
    private static final String BASE = "https://example.org/news/feed";
    private static final Store.Feed FEED = new Store.Feed(BASE, "Imported name");

    @Test public void rssReadsProviderSummaryDateLinkAndThumbnail() throws Exception {
        List<Store.Post> posts = parse("""
                <rss version="2.0" xmlns:media="http://search.yahoo.com/mrss/"><channel>
                  <title>Example News</title>
                  <item><title>Headline</title><description>First &amp; second</description>
                    <pubDate>Tue, 3 Jun 2025 09:15:00 GMT</pubDate><link>story</link>
                    <media:thumbnail url="/photo.jpg"/></item>
                  <item><title>Duplicate</title><link>story</link></item>
                </channel></rss>
                """);
        assertEquals(List.of(new Store.Post("Headline", "https://example.org/news/story",
                "Example News", "First & second", Instant.parse("2025-06-03T09:15:00Z").toEpochMilli(),
                "https://example.org/photo.jpg")), posts);
    }

    @Test public void rssSkipsNamespacedLinksWithoutArticleText() throws Exception {
        List<Store.Post> posts = parse("""
                <rss xmlns:atom="http://www.w3.org/2005/Atom"><channel><item>
                  <title>A story</title><atom:link href="/metadata" rel="self"/>
                  <link>/story</link><guid isPermaLink="false">42</guid>
                </item></channel></rss>
                """);
        assertEquals(1, posts.size());
        assertEquals("https://example.org/story", posts.get(0).url());
    }

    @Test public void atomUsesAlternateLinkAndPublishedDate() throws Exception {
        List<Store.Post> posts = parse("""
                <feed xmlns="http://www.w3.org/2005/Atom"><entry>
                  <title>A post</title><link rel="self" href="/entry.xml"/><link href="/article"/>
                  <link rel="enclosure" type="image/png" href="/cover.png"/>
                  <published>2025-06-03T09:15:00+01:00</published><updated>2025-06-05T09:15:00Z</updated>
                  <summary>A summary</summary>
                </entry></feed>
                """);
        assertEquals(List.of(new Store.Post("A post", "https://example.org/article", "Imported name",
                "A summary", Instant.parse("2025-06-03T08:15:00Z").toEpochMilli(),
                "https://example.org/cover.png")), posts);
    }

    @Test public void keepsEveryUniqueStoryInFeed() throws Exception {
        StringBuilder xml = new StringBuilder("<rss><channel>");
        for (int i = 0; i < 125; i++) {
            xml.append("<item><link>/post/").append(i).append("</link></item>");
        }
        xml.append("</channel></rss>");
        List<Store.Post> posts = parse(xml.toString());
        assertEquals(125, posts.size());
        assertEquals("https://example.org/post/124", posts.get(124).url());
    }

    @Test public void nestedOpmlRoundTripsEscapedFeedNamesAndUrls() throws Exception {
        List<Store.Feed> imported = FeedXml.importOpml(bytes("""
                <opml version="2.0"><body><outline text="News">
                  <outline text="News &amp; Analysis" xmlUrl="https://example.org/?a=1&amp;b=2"/>
                  <outline title="Duplicate" xmlUrl="https://example.org/?a=1&amp;b=2"/>
                  <outline title="Other" xmlUrl="https://other.example/feed"/>
                </outline></body></opml>
                """));
        assertEquals(List.of(new Store.Feed("https://example.org/?a=1&b=2", "News & Analysis"),
                new Store.Feed("https://other.example/feed", "Other")), imported);
        ByteArrayOutputStream export = new ByteArrayOutputStream();
        FeedXml.exportOpml(export, imported);
        assertEquals(imported, FeedXml.importOpml(new ByteArrayInputStream(export.toByteArray())));
    }

    @Test public void readsPublisherTitleEvenWithoutPostsAndKeepsMeaningfulImportedNames() throws Exception {
        var parsed = FeedXml.parse(bytes("<rss><channel><title>Publisher &amp; News</title></channel></rss>"),
                FEED, BASE, UnaryOperator.identity());
        assertTrue(parsed.posts().isEmpty());
        assertEquals("Publisher & News", FeedXml.exportTitle(new Store.Feed(BASE, BASE), parsed.title()));
        assertEquals("Imported name", FeedXml.exportTitle(FEED, parsed.title()));
    }

    @Test public void writesFriendlyNamesToBothOpmlAttributes() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        FeedXml.exportOpml(output, List.of(new Store.Feed("https://www.example.org/rss", "")));
        String opml = output.toString(StandardCharsets.UTF_8);
        assertTrue(opml.contains("text=\"example.org\""));
        assertTrue(opml.contains("title=\"example.org\""));
        assertTrue(opml.contains("xmlUrl=\"https://www.example.org/rss\""));
    }

    @Test public void rejectsDoctypeAndUnsupportedUrlSchemes() {
        assertThrows(IllegalArgumentException.class, () -> FeedXml.importOpml(bytes("""
                <!DOCTYPE opml [<!ENTITY remote SYSTEM "https://example.org/private">]>
                <opml><body>&remote;</body></opml>
                """)));
        assertEquals("", FeedXml.webUrl("file:///sdcard/feed.xml", ""));
        assertEquals("", FeedXml.webUrl("javascript:alert(1)", BASE));
        assertEquals("", FeedXml.webUrl("https://user:pass@example.org/feed", ""));
    }

    @Test public void truncationPreservesUnicodeCodePoints() {
        assertEquals("A😀", FeedXml.limit("A😀B", 2));
        assertEquals("", FeedXml.limit("A😀B", 0));
        assertEquals("A😀B", FeedXml.limit("A😀B", 4));
    }

    private static List<Store.Post> parse(String xml) throws Exception {
        return FeedXml.parse(bytes(xml), FEED, BASE, UnaryOperator.identity()).posts();
    }

    private static ByteArrayInputStream bytes(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }
}

