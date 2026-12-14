package io.jenkins.plugins.worktile.service;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import io.jenkins.plugins.worktile.client.ApiConnection;
import io.jenkins.plugins.worktile.client.BuildClient;
import io.jenkins.plugins.worktile.client.DeployClient;
import io.jenkins.plugins.worktile.client.EnvironmentClient;
import io.jenkins.plugins.worktile.model.*;
import okhttp3.OkHttpClient;

import java.io.IOException;

public class WTRestApiService implements BuildClient, DeployClient, EnvironmentClient {

  private final Gson gson =
      new GsonBuilder()
          .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
          .create();

  private final String baseURL;
  private final ApiConnection apiConnection;

  public WTRestApiService(String endpoint, String token) {
    this.baseURL = endpoint;
    OkHttpClient.Builder builder = new OkHttpClient.Builder();
    OkHttpClient client = builder.build();
    this.apiConnection = new ApiConnection(token, client);
  }

  @Override
  public WTBuildSchema createBuild(WTBuildEntity entity) throws IOException, WTRestException {
    String path = this.baseURL + "/devops/builds";
    String json = this.apiConnection.executePost(path, entity);
    return gson.fromJson(json, WTBuildSchema.class);
  }

  @Override
  public WTBuildSchema updateBuild(String buildId, WTBuildEntity entity)
      throws IOException, WTRestException {
    String path = this.baseURL + "/devops/builds/" + buildId;
    String json = this.apiConnection.executePut(path, entity);
    return gson.fromJson(json, WTBuildSchema.class);
  }

  @Override
  public WTDeploySchema createDeploy(WTDeployEntity entity) throws IOException, WTRestException {
    String path = this.baseURL + "/devops/deploys";
    String json = this.apiConnection.executePost(path, entity);
    return gson.fromJson(json, WTDeploySchema.class);
  }

  @Override
  public WTDeploySchema updateDeploy(String deployId, WTDeployEntity entity)
      throws IOException, WTRestException {
    String path = this.baseURL + "/devops/deploys/" + deployId;
    String json = this.apiConnection.executePut(path, entity);
    return gson.fromJson(json, WTDeploySchema.class);
  }

  @Override
  public WTPaginationResponse<WTEnvironmentSchema> listEnvironments()
      throws IOException, WTRestException {
    String path = this.baseURL + "/devops/environments?page_index=0&page_size=100";
    String json = this.apiConnection.executeGet(path);
    return gson.fromJson(
        json, new TypeToken<WTPaginationResponse<WTEnvironmentSchema>>() {}.getType());
  }

  @Override
  public WTEnvironmentSchema getEnvironmentByName(String name) throws IOException, WTRestException {
    String path = this.baseURL + "/devops/environments?page_index=0&page_size=100&name=" + name;
    String json = this.apiConnection.executeGet(path);
    WTPaginationResponse<WTEnvironmentSchema> response =
        gson.fromJson(
            json, new TypeToken<WTPaginationResponse<WTEnvironmentSchema>>() {}.getType());
    return response.values.length == 0 ? null : response.values[0];
  }

  @Override
  public WTEnvironmentSchema deleteEnvironment(String id) throws IOException, WTRestException {
    String path = this.baseURL + "/devops/environments/" + id;
    String json = this.apiConnection.executeDelete(path);
    return gson.fromJson(json, WTEnvironmentSchema.class);
  }

  @Override
  public WTEnvironmentSchema createEnvironment(WTEnvironmentEntity entity)
      throws IOException, WTRestException {
    String path = this.baseURL + "/devops/environments";
    String json = this.apiConnection.executePost(path, entity);
    return gson.fromJson(json, WTEnvironmentSchema.class);
  }
}
