package io.jenkins.plugins.worktile;

import hudson.model.Run;
import org.junit.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;
import static org.mockito.Matchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import java.util.regex.Pattern;
import java.util.regex.Matcher;
import java.util.*;

public class WTHelperTest {

    @Test
    public void testIsURL1() {
        assertTrue(WTHelper.isURL("https://ww.pingcode.com"));
        assertFalse(WTHelper.isURL("hello, world"));
    }

    @Test
    public void testApiV2() {
        assertEquals("https://open.pingcode.com/v2", WTHelper.apiV2("https://open.pingcode.com"));
    }

    @Test
    public void testGetWorkItems() {
        /* pattern */
        List<String> items1 = WTHelper.formatWorkItems(Arrays.asList("#PLM-000", "#PLM-0001"));
        assertEquals(2, items1.size());
        items1.forEach(item -> {
            assertFalse(item.startsWith("#"));
        });
    }

    @Test
    public void testBuildName() {
        String fullName = "fyt-jenkins-demo #10";
        int index = fullName.lastIndexOf("#");
        String name = fullName.substring(0, index).trim();
        assertEquals(name, "fyt-jenkins-demo");
    }

    @Test
    public void testGetReviewResult() throws IOException {
        Run<?, ?> run = mock(Run.class);
        when(run.getLog(anyInt())).thenReturn(Arrays.asList("using credential 0eb6598a-7c2a-4ef2-a2eb-64934de6b415",
                "hello, world", "Run test cases  38369", " 788 passing (13s)", "Statements   : 92.55% ( 3129/3381 )"));

        String matched = WTHelper.resolveOverview(run, "^*passing", "");
        assertEquals(matched, " 788 passing (13s)");

        String Statements = WTHelper.resolveOverview(run, "Statements", "");
        assertEquals(Statements, "Statements   : 92.55% ( 3129/3381 )");

        String defaultValue = WTHelper.resolveOverview(run, "Nothing for matching", "defaultSummary");
        assertEquals(defaultValue, "defaultSummary");
    }

    @Test
    public void parseWorkItemIdentifier() {
        Pattern pattern = io.jenkins.plugins.worktile.resolver.WorkItemResolver.pattern;
        Set<String> collection = new HashSet<>();
        collection.add("fix(test): #FLW1-1");
        collection.add("fix(test): #FLW-2");
        collection.add("feat: #flw-24947 lowercase");
        collection.add("ignore #ABCDEFGHIJKLMNOP-1");

        Set<String> sets = new HashSet<>();
        collection.forEach(item -> {
            Matcher matcher = pattern.matcher(item);
            while (matcher.find()) {
                sets.add(matcher.group().toUpperCase());
            }
        });
        assertTrue(sets.contains("#FLW1-1"));
        assertTrue(sets.contains("#FLW-2"));
        assertTrue(sets.contains("#FLW-24947"));
        assertFalse(sets.contains("#ABCDEFGHIJKLMNOP-1"));
    }

    @Test
    public void parseSpecifiedWorkItemsNormalizesAndFilters() {
        String[] ids = WTHelper.parseSpecifiedWorkItems(" plm-100 , #FLW-24947, bad_id, , #ABC , #ok-1 ");
        List<String> list = Arrays.asList(ids);
        assertEquals(3, list.size());
        assertTrue(list.contains("PLM-100"));
        assertTrue(list.contains("FLW-24947"));
        assertTrue(list.contains("OK-1"));
        assertFalse(list.contains("BAD_ID"));
        assertFalse(list.contains("ABC"));
    }
}
