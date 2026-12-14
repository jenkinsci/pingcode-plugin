package io.jenkins.plugins.worktile.client;

import io.jenkins.plugins.worktile.model.WTBuildEntity;
import io.jenkins.plugins.worktile.model.WTBuildSchema;
import io.jenkins.plugins.worktile.model.WTRestException;

import java.io.IOException;

public interface BuildClient {
  WTBuildSchema createBuild(WTBuildEntity entity) throws IOException, WTRestException;

  WTBuildSchema updateBuild(String buildId, WTBuildEntity entity) throws IOException, WTRestException;
}
