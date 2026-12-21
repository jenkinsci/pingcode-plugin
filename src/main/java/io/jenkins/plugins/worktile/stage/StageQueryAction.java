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

    public static final class Api {
        public V1 getV1() { return new V1(); }
    }

    public static final class V1 {
        public Stages getStages() { return new Stages(); }
    }

    public static final class Stages {
        public void doIndex(StaplerRequest request, StaplerResponse response,
                @QueryParameter("job_full_name") String fullName) throws IOException, InterruptedException {
            if (!"GET".equals(request.getMethod())) {
                response.sendError(405);
                return;
            }
            if (fullName == null || fullName.isEmpty()) {
                response.sendError(422);
                return;
            }
            WorkflowJob job = Jenkins.get().getItemByFullName(fullName, WorkflowJob.class);
            if (job == null) {
                response.sendError(404);
                return;
            }
            List<String> names;
            try {
                names = StageDefinitions.names(job);
            } catch (org.acegisecurity.AccessDeniedException ex) {
                response.sendError(403);
                return;
            } catch (StageDefinitions.UnsupportedDefinitionException ex) {
                response.sendError(422);
                return;
            } catch (IOException ex) {
                response.sendError(502);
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
    }
}
