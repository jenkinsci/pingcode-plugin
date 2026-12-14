package io.jenkins.plugins.worktile.client;

import io.jenkins.plugins.worktile.model.WTDeployEntity;
import io.jenkins.plugins.worktile.model.WTDeploySchema;
import io.jenkins.plugins.worktile.model.WTRestException;

import java.io.IOException;

public interface DeployClient {
  WTDeploySchema createDeploy(WTDeployEntity entity) throws IOException, WTRestException;

  WTDeploySchema updateDeploy(String deployId, WTDeployEntity entity) throws IOException, WTRestException;
}
