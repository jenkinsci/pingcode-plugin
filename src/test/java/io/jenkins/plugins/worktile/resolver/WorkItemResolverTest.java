package io.jenkins.plugins.worktile.resolver;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class WorkItemResolverTest {

    private Set<String> extract(String text) {
        Set<String> sets = new HashSet<>();
        Matcher matcher = WorkItemResolver.pattern.matcher(text);
        while (matcher.find()) {
            sets.add(matcher.group().toUpperCase());
        }
        return sets;
    }

    @Test
    public void matchesHashPrefixDashNumber() {
        Set<String> ids = extract("terry/#PLM-100/#PLM-101");
        assertEquals(2, ids.size());
        assertTrue(ids.contains("#PLM-100"));
        assertTrue(ids.contains("#PLM-101"));
    }

    @Test
    public void requiresNumericSuffix() {
        assertFalse(extract("see #ABC").contains("#ABC"));
        assertTrue(extract("see #ABC-1").contains("#ABC-1"));
    }

    @Test
    public void uppercasesLowercaseMatches() {
        assertTrue(extract("fix: #flw-24947").contains("#FLW-24947"));
    }

    @Test
    public void rejectsPrefixLongerThanFifteen() {
        assertFalse(extract("#ABCDEFGHIJKLMNOP-1").contains("#ABCDEFGHIJKLMNOP-1"));
        assertTrue(extract("#ABCDEFGHIJKLMNO-1").contains("#ABCDEFGHIJKLMNO-1"));
    }

    @Test
    public void rejectsUnderscore() {
        Set<String> ids = extract("x #FLW_1-2 y");
        assertFalse(ids.contains("#FLW_1-2"));
        assertFalse(ids.contains("#FLW"));
    }

    @Test
    public void stopsAtPathOrSpaceBoundary() {
        Set<String> ids = extract("terry/#PLM-100/#PLM-101 and #ABC-2 done");
        assertTrue(ids.contains("#PLM-100"));
        assertTrue(ids.contains("#PLM-101"));
        assertTrue(ids.contains("#ABC-2"));
    }
}
