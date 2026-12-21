package io.jenkins.plugins.worktile.model;

import com.google.gson.annotations.SerializedName;

import hudson.EnvVars;
import hudson.FilePath;
import hudson.model.Run;
import hudson.model.TaskListener;
import io.jenkins.plugins.worktile.WTHelper;
import io.jenkins.plugins.worktile.resolver.WorkItemResolver;

public class WTDeployEntity {
    public String releaseName;
    public String status;
    public String envId;
    public String releaseUrl;
    public long startAt;
    public long endAt;
    public long duration;
    @SerializedName("workitem_identifiers")
    public String[] workItemIdentifiers;

    public static WTDeployEntity from(Run<?, ?> run, FilePath workspace, TaskListener listener, String releaseName,
            String releaseUrl, String specifiedWorkItems, String envId, boolean isTagged) {
        return WTDeployEntity.from(run, workspace, listener, null, releaseName, releaseUrl, specifiedWorkItems, envId, isTagged);
    }

    public static WTDeployEntity from(Run<?, ?> run, FilePath workspace, TaskListener listener, String status,
            String releaseName, String releaseUrl, String specifiedWorkItems, String envId, boolean isTagged) {
        WTDeployEntity entity = new WTDeployEntity();

        if (status == null) {
            String autoStatus = WTHelper.statusOfRun(run);
            status = autoStatus.equals("success") ? Status.Deployed.getValue() : Status.NotDeployed.getValue();
        }

        EnvVars vars = WTHelper.safeEnvVars(run);
        entity.releaseName = vars.expand(releaseName);
        entity.releaseUrl = optionalReleaseUrl(vars.expand(releaseUrl));
        entity.envId = envId;
        entity.status = status;
        entity.startAt = WTHelper.toSafeTs(run.getStartTimeInMillis());
        entity.endAt = WTHelper.toSafeTs(System.currentTimeMillis());
        entity.duration = Math.subtractExact(entity.endAt, entity.startAt);

        if (specifiedWorkItems != null && specifiedWorkItems.length() > 0) {
            entity.workItemIdentifiers = WTHelper.parseSpecifiedWorkItems(vars.expand(specifiedWorkItems));
        }
        else {
            entity.workItemIdentifiers = new WorkItemResolver(run, workspace, listener, isTagged)//
                .resolve()//
                .toArray(new String[0]);
        }

        return entity;
    }

    static String optionalReleaseUrl(String releaseUrl) {
        if (WTHelper.isBlank(releaseUrl)) {
            return null;
        }
        return releaseUrl.trim();
    }

    public String toString() {
        return WTHelper.prettyJSON(this);
    }

    public enum Status {
        Deployed("deployed"), NotDeployed("not_deployed");

        private final String value;

        Status(String deploy) {
            this.value = deploy;
        }

        public String getValue() {
            return value;
        }
    }
}
