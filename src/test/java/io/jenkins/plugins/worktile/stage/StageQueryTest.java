package io.jenkins.plugins.worktile.stage;

import java.util.Arrays;
import java.util.Collections;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.JenkinsRule;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

public class StageQueryTest {
    @Rule public JenkinsRule j = new JenkinsRule();

    @Test public void beforeFirstBuild() throws Exception {
        WorkflowJob job = j.jenkins.createProject(WorkflowJob.class, "pipeline");
        job.setDefinition(new CpsFlowDefinition("pipeline { agent any; stages { stage('编译') { steps { echo 'x' } }; stage('生产部署') { when { branch 'main' }; steps { echo 'y' } } } }", true));
        assertEquals(Arrays.asList("编译", "生产部署"), StageDefinitions.names(job));
        assertNull(job.getLastBuild());
    }

    @Test public void revisionChangeAndNestedParallel() throws Exception {
        WorkflowJob job = j.jenkins.createProject(WorkflowJob.class, "pipeline");
        job.setDefinition(new CpsFlowDefinition("pipeline { stages { stage('old') { parallel { stage('branch') { steps { echo 'x' } } } } } }", true));
        assertEquals(Collections.singletonList("old"), StageDefinitions.names(job));
        job.setDefinition(new CpsFlowDefinition("pipeline { stages { stage('new') { steps { echo 'y' } } } }", true));
        assertEquals(Collections.singletonList("new"), StageDefinitions.names(job));
        assertNull(job.getLastBuild());
    }

    @Test public void rejectsDuplicateAndDynamicNamesWithoutRunningScript() {
        assertUnsupported("pipeline { stages { stage('x') {}; stage('x') {} } }");
        assertUnsupported("pipeline { stages { stage(\"${env.BRANCH_NAME}\") {} } }");
        String key = "stage.query.must.not.run";
        System.clearProperty(key);
        StageDefinitions.parse("pipeline { stages { stage('x') { steps { script { System.setProperty('stage.query.must.not.run', 'yes') } } } } }");
        assertNull(System.getProperty(key));
    }

    private void assertUnsupported(String script) {
        try {
            StageDefinitions.parse(script);
            fail("Expected unsupported definition");
        } catch (StageDefinitions.UnsupportedDefinitionException expected) {
            // Static parsing must never execute the Jenkinsfile.
        }
    }
}
