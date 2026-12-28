package io.jenkins.plugins.worktile.stage;

import java.util.Arrays;
import java.util.Collections;
import java.io.PrintWriter;
import java.io.File;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import hudson.plugins.git.GitSCM;
import hudson.plugins.git.BranchSpec;
import hudson.plugins.git.UserRemoteConfig;
import jenkins.plugins.git.GitSCMSource;
import jenkins.plugins.git.traits.BranchDiscoveryTrait;
import jenkins.branch.BranchSource;
import org.jenkinsci.plugins.workflow.multibranch.WorkflowMultiBranchProject;
import hudson.model.Item;
import hudson.model.User;
import jenkins.model.Jenkins;
import org.acegisecurity.Authentication;
import org.acegisecurity.context.SecurityContextHolder;
import org.jvnet.hudson.test.MockAuthorizationStrategy;
import org.jenkinsci.plugins.workflow.cps.CpsScmFlowDefinition;
import java.io.StringWriter;
import org.kohsuke.stapler.StaplerRequest;
import org.kohsuke.stapler.StaplerResponse;
import static org.mockito.Mockito.*;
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
        job.setDefinition(new CpsFlowDefinition("pipeline { agent any; stages { stage('old') { parallel { stage('branch') { steps { echo 'x' } } } } } }", true));
        assertEquals(Collections.singletonList("old"), StageDefinitions.names(job));
        job.setDefinition(new CpsFlowDefinition("pipeline { agent any; stages { stage('new') { steps { echo 'y' } } } }", true));
        assertEquals(Collections.singletonList("new"), StageDefinitions.names(job));
        assertNull(job.getLastBuild());
    }

    @Test public void rejectsDuplicateAndDynamicNamesWithoutRunningScript() {
        assertUnsupported("pipeline { agent any; stages { stage('x') {}; stage('x') {} } }");
        assertUnsupported("pipeline { agent any; stages { stage(\"${env.BRANCH_NAME}\") {} } }");
        String key = "stage.query.must.not.run";
        System.clearProperty(key);
        StageDefinitions.parse("pipeline { agent any; stages { stage('x') { steps { script { System.setProperty('stage.query.must.not.run', 'yes') } } } } }");
        assertNull(System.getProperty(key));
    }

    @Test public void scmScriptPathAndRevisionBeforeFirstBuild() throws Exception {
        File repo = Files.createTempDirectory("stage-query-git").toFile();
        git(repo, "init");
        git(repo, "config", "user.email", "test@example.invalid");
        git(repo, "config", "user.name", "Stage Test");
        File script = new File(repo, "ci/Jenkinsfile");
        script.getParentFile().mkdirs();
        Files.write(script.toPath(), "pipeline { agent any; stages { stage('first') { steps { echo 'x' } } } }".getBytes(StandardCharsets.UTF_8));
        git(repo, "add", ".");
        git(repo, "commit", "-m", "first");
        WorkflowJob job = j.jenkins.createProject(WorkflowJob.class, "scm");
        job.setDefinition(new CpsScmFlowDefinition(new GitSCM(Collections.singletonList(new UserRemoteConfig(repo.getAbsolutePath(), null, null, null)),
                Collections.singletonList(new BranchSpec("*/master")), false, Collections.emptyList(), null, null,
                Collections.emptyList()), "ci/Jenkinsfile"));
        assertEquals(Collections.singletonList("first"), StageDefinitions.names(job));
        assertNull(job.getLastBuild());
        Files.write(script.toPath(), "pipeline { agent any; stages { stage('second') { steps { echo 'y' } } } }".getBytes(StandardCharsets.UTF_8));
        git(repo, "add", ".");
        git(repo, "commit", "-m", "second");
        assertEquals(Collections.singletonList("second"), StageDefinitions.names(job));
    }

    private void git(File repo, String... args) throws Exception {
        java.util.List<String> command = new java.util.ArrayList<>();
        command.add("git");
        command.addAll(Arrays.asList(args));
        Process process = new ProcessBuilder(command).directory(repo).redirectErrorStream(true).start();
        if (process.waitFor() != 0) fail("git fixture command failed: " + command);
    }

    @Test public void multibranchBeforeFirstBuildUsesCurrentBranchRevision() throws Exception {
        File repo = Files.createTempDirectory("stage-query-multibranch").toFile();
        git(repo, "init");
        git(repo, "checkout", "-B", "master");
        git(repo, "config", "user.email", "test@example.invalid");
        git(repo, "config", "user.name", "Stage Test");
        File script = new File(repo, "Jenkinsfile");
        Files.write(script.toPath(), "pipeline { agent any; stages { stage('branch-v1') { steps { echo 'x' } } } }".getBytes(StandardCharsets.UTF_8));
        git(repo, "add", ".");
        git(repo, "commit", "-m", "first");
        git(repo, "checkout", "-b", "feature");
        Files.write(script.toPath(), "pipeline { agent any; stages { stage('feature-stage') { steps { echo 'z' } } } }".getBytes(StandardCharsets.UTF_8));
        git(repo, "add", ".");
        git(repo, "commit", "-m", "feature");
        git(repo, "checkout", "master");
        WorkflowMultiBranchProject project = j.jenkins.createProject(WorkflowMultiBranchProject.class, "branches");
        GitSCMSource source = new GitSCMSource(repo.getAbsolutePath());
        source.setTraits(Collections.singletonList(new BranchDiscoveryTrait()));
        project.getSourcesList().add(new BranchSource(source));
        index(project);
        WorkflowJob master = project.getItem("master");
        WorkflowJob feature = project.getItem("feature");
        org.junit.Assert.assertNotNull("Indexed branches: " + project.getItems(), master);
        org.junit.Assert.assertNotNull("Indexed branches: " + project.getItems(), feature);
        assertEquals(Collections.singletonList("branch-v1"), StageDefinitions.names(master));
        assertEquals(Collections.singletonList("feature-stage"), StageDefinitions.names(feature));
        Files.write(script.toPath(), "pipeline { agent any; stages { stage('branch-v2') { steps { echo 'y' } } } }".getBytes(StandardCharsets.UTF_8));
        git(repo, "add", ".");
        git(repo, "commit", "-m", "second");
        index(project);
        assertEquals(Collections.singletonList("branch-v2"), StageDefinitions.names(master));
        assertEquals(Collections.singletonList("feature-stage"), StageDefinitions.names(feature));
    }

    private void index(WorkflowMultiBranchProject project) throws Exception {
        project.scheduleBuild2(0);
        j.waitUntilNoActivity();
    }

    @Test public void parserRejectsScriptedAndMalformed() {
        assertUnsupported("node { stage('x') { echo 'x' } }");
        assertUnsupported("pipeline { agent any; stages { stage('x') {");
    }

    @Test public void httpGetWithoutTrailingSlashReturnsStages() throws Exception {
        WorkflowJob job = j.jenkins.createProject(WorkflowJob.class, "team");
        job.setDefinition(new CpsFlowDefinition("pipeline { agent any; stages { stage('build') { steps { echo 'x' } } } }", true));
        HttpURLConnection connection = (HttpURLConnection) new URL(j.getURL(),
                "pingcode/api/v1/stages?job_full_name=team").openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setRequestMethod("GET");
        assertEquals(200, connection.getResponseCode());
        assertEquals("{\"job_full_name\":\"team\",\"stages\":[{\"name\":\"build\"}]}", read(connection.getInputStream()));
    }

    private static String read(InputStream input) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[256];
        int n;
        while ((n = input.read(buffer)) >= 0) output.write(buffer, 0, n);
        return new String(output.toByteArray(), StandardCharsets.UTF_8);
    }

    @Test public void endpointReturnsNamesAndSafeErrors() throws Exception {
        WorkflowJob job = j.jenkins.createProject(WorkflowJob.class, "team");
        job.setDefinition(new CpsFlowDefinition("pipeline { agent any; stages { stage('build') { steps { echo 'x' } } } }", true));
        StringWriter success = new StringWriter();
        StaplerResponse ok = mock(StaplerResponse.class);
        when(ok.getWriter()).thenReturn(new PrintWriter(success));
        StaplerRequest request = mock(StaplerRequest.class);
        when(request.getMethod()).thenReturn("GET");
        new StageQueryAction.V1().doStages(request, ok, job.getFullName());
        assertEquals("{\"job_full_name\":\"team\",\"stages\":[{\"name\":\"build\"}]}", success.toString());

        StringWriter missing = new StringWriter();
        StaplerResponse notFound = mock(StaplerResponse.class);
        when(notFound.getWriter()).thenReturn(new PrintWriter(missing));
        new StageQueryAction.V1().doStages(request, notFound, "unknown");
        verify(notFound).setStatus(404);
        assertEquals("{\"error_code\":\"JOB_NOT_FOUND\"}", missing.toString());

        job.setDefinition(new CpsFlowDefinition("node { echo 'scripted' }", true));
        StringWriter invalid = new StringWriter();
        StaplerResponse unsupported = mock(StaplerResponse.class);
        when(unsupported.getWriter()).thenReturn(new PrintWriter(invalid));
        new StageQueryAction.V1().doStages(request, unsupported, job.getFullName());
        verify(unsupported).setStatus(422);
        assertEquals("{\"error_code\":\"UNSUPPORTED_DEFINITION\"}", invalid.toString());
    }

    @Test public void endpointPermissionDoesNotLeakJobNames() throws Exception {
        WorkflowJob job = j.jenkins.createProject(WorkflowJob.class, "private-job");
        job.setDefinition(new CpsFlowDefinition("pipeline { agent any; stages { stage('secret') { steps { echo 'x' } } } }", true));
        j.jenkins.setSecurityRealm(j.createDummySecurityRealm());
        j.jenkins.setAuthorizationStrategy(new MockAuthorizationStrategy()
                .grant(Jenkins.READ).everywhere().to("reader", "hidden")
                .grant(Item.READ).everywhere().to("reader"));
        Authentication previous = SecurityContextHolder.getContext().getAuthentication();
        try {
            SecurityContextHolder.getContext().setAuthentication(User.getById("reader", true).impersonate());
            assertStatusAndCode(job.getFullName(), 403, "FORBIDDEN");
            SecurityContextHolder.getContext().setAuthentication(User.getById("hidden", true).impersonate());
            assertStatusAndCode(job.getFullName(), 404, "JOB_NOT_FOUND");
        } finally {
            SecurityContextHolder.getContext().setAuthentication(previous);
        }
    }

    private void assertStatusAndCode(String fullName, int status, String code) throws Exception {
        StringWriter body = new StringWriter();
        StaplerResponse response = mock(StaplerResponse.class);
        when(response.getWriter()).thenReturn(new PrintWriter(body));
        StaplerRequest request = mock(StaplerRequest.class);
        when(request.getMethod()).thenReturn("GET");
        new StageQueryAction.V1().doStages(request, response, fullName);
        verify(response).setStatus(status);
        assertEquals("{\"error_code\":\"" + code + "\"}", body.toString());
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
