package io.jenkins.plugins.worktile;

import hudson.util.StreamTaskListener;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class WTLoggerTest {

    @Test
    public void errorUsesPingCodePrefix() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        StreamTaskListener listener = new StreamTaskListener(out, StandardCharsets.UTF_8);
        new WTLogger(listener).error("'release_url'不是有效的字符串(不是URL格式)");

        String text = out.toString(StandardCharsets.UTF_8.name());
        assertTrue(text.contains("PINGCODE - [ERROR] 'release_url'不是有效的字符串(不是URL格式)"));
        assertFalse(text.contains("WT - [ERROR]"));
        assertFalse(text.contains("please issue this problem"));
        assertFalse(text.contains("https://github.com/jenkinsci/pingcode-plugin/issues"));
    }
}
