package io.jenkins.plugins.worktile.stage;

import com.google.gson.Gson;
import hudson.Extension;
import hudson.model.RootAction;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import jenkins.model.Jenkins;
import jenkins.security.stapler.StaplerAccessibleType;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.kohsuke.stapler.QueryParameter;
import org.kohsuke.stapler.StaplerRequest;
import org.kohsuke.stapler.StaplerResponse;

/** GET /pingcode/api/v1/stages?job_full_name=... */
@Extension
public final class StageQueryAction implements RootAction {
    @Override public String getIconFileName() { return null; }
    @Override public String getDisplayName() { return null; }
    @Override public String getUrlName() { return "pingcode"; }

    public Api getApi() { return new Api(); }

    @StaplerAccessibleType
    public static final class Api {
        public V1 getV1() { return new V1(); }
    }

    @StaplerAccessibleType
    public static final class V1 {
        public void doStages(StaplerRequest request, StaplerResponse response,
                @QueryParameter("job_full_name") String fullName) throws IOException, InterruptedException {
            if (!"GET".equals(request.getMethod())) {
                error(response, 405, "METHOD_NOT_ALLOWED");
                return;
            }
            if (fullName == null || fullName.isEmpty()) {
                error(response, 422, "INVALID_REQUEST");
                return;
            }
            // An authenticated caller lacking Jenkins.READ gets 403. Item lookup
            // intentionally hides jobs without Item.READ as 404, avoiding name disclosure.
            try {
                Jenkins.get().checkPermission(Jenkins.READ);
            } catch (org.acegisecurity.AccessDeniedException ex) {
                error(response, 403, "FORBIDDEN");
                return;
            }
            WorkflowJob job = Jenkins.get().getItemByFullName(fullName, WorkflowJob.class);
            if (job == null) {
                error(response, 404, "JOB_NOT_FOUND");
                return;
            }
            List<String> names;
            try {
                names = StageDefinitions.names(job);
            } catch (org.acegisecurity.AccessDeniedException ex) {
                error(response, 403, "FORBIDDEN");
                return;
            } catch (StageDefinitions.UnsupportedDefinitionException ex) {
                error(response, 422, "UNSUPPORTED_DEFINITION");
                return;
            } catch (IOException ex) {
                error(response, 502, "SCM_UNREADABLE");
                return;
            }
            List<Map<String, String>> stages = new ArrayList<>();
            for (String name : names) stages.add(Collections.singletonMap("name", name));
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("job_full_name", job.getFullName());
            result.put("stages", stages);
            response.setContentType("application/json;charset=UTF-8");
            new Gson().toJson(result, response.getWriter());
        }

        private void error(StaplerResponse response, int status, String code) throws IOException {
            response.setStatus(status);
            response.setContentType("application/json;charset=UTF-8");
            new Gson().toJson(Collections.singletonMap("error_code", code), response.getWriter());
        }
    }
}
