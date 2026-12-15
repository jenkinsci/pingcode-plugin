package io.jenkins.plugins.worktile.service;

import hudson.model.Run;
import io.jenkins.plugins.worktile.MemoryTokenStore;
import io.jenkins.plugins.worktile.WTBuildRecordAction;
import io.jenkins.plugins.worktile.WTDeployRecordAction;
import io.jenkins.plugins.worktile.WTGlobalConfiguration;
import io.jenkins.plugins.worktile.WTHelper;
import io.jenkins.plugins.worktile.model.*;
import io.jenkins.plugins.worktile.resolver.SecretResolver;

import java.io.IOException;
import java.util.Objects;
import java.util.logging.Logger;

public class PCService {
    private final Logger log = Logger.getLogger(PCService.class.getName());

    private final PCTokenService tokenService;
    private final String clientId;
    private final String clientSecret;
    private final String baseURL;

    public PCService() {
        this(//
                WTHelper.apiV2(WTGlobalConfiguration.get().getEndpoint()), //
                WTGlobalConfiguration.get().getClientId(), //
                SecretResolver.getSecretOf(WTGlobalConfiguration.get().getCredentialsId()).get()//
        );
    }

    public PCService(String baseURL, String clientId, String clientSecret) {
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.baseURL = baseURL;
        this.tokenService = new PCTokenService(baseURL, clientId, clientSecret);
    }

    public void doConnectTest() throws IOException, WTRestException {
        tokenService.getTokenFromApi();
    }

    public boolean syncBuild(Run<?, ?> run, WTBuildEntity entity) throws IOException, WTRestException {
        PCApiClient api = this.getApiClient();
        WTBuildRecordAction action = run.getAction(WTBuildRecordAction.class);
        if (action != null && WTHelper.isNotBlank(action.getBuildId())) {
            api.updateBuild(action.getBuildId(), entity);
            return true;
        }

        WTBuildSchema created = api.createBuild(entity);
        if (created != null && WTHelper.isNotBlank(created.id)) {
            run.addOrReplaceAction(new WTBuildRecordAction(created.id));
            run.save();
        }
        return false;
    }

    public void createBuild(WTBuildEntity entity) throws IOException, WTRestException {
        this.getApiClient().createBuild(entity);
    }

    private PCApiClient getApiClient() {
        WTTokenEntity token = MemoryTokenStore.get(clientId, clientSecret);
        if (token == null || token.isExpired()) {
            try {
                token = tokenService.getTokenFromApi();
                boolean putResult = MemoryTokenStore.put(clientId, clientSecret, token);
                log.info("[INFO]: put token " + putResult);
            } //
            catch (Exception e) {
                log.warning("[ERROR]: get token from api error " + e.getMessage());
            }
        }
        return new PCApiClient(baseURL, Objects.requireNonNull(token).accessToken);
    }

    public boolean syncDeploy(Run<?, ?> run, WTDeployEntity entity) throws IOException, WTRestException {
        PCApiClient api = this.getApiClient();
        String envId = entity.envId;
        WTDeployRecordAction action = run.getAction(WTDeployRecordAction.class);
        if (action != null && WTHelper.isNotBlank(envId)) {
            String existingId = action.getDeployId(envId);
            if (WTHelper.isNotBlank(existingId)) {
                api.updateDeploy(existingId, entity);
                return true;
            }
        }

        WTDeploySchema created = api.createDeploy(entity);
        if (created != null && WTHelper.isNotBlank(created.id) && WTHelper.isNotBlank(envId)) {
            if (action == null) {
                action = new WTDeployRecordAction();
                run.addOrReplaceAction(action);
            }
            action.putDeployId(envId, created.id);
            run.save();
        }
        return false;
    }

    public void createDeploy(WTDeployEntity entity) throws IOException, WTRestException {
        this.getApiClient().createDeploy(entity);
    }

    /**
     * Resolve an environment by name, creating it when missing.
     *
     * @return environment id
     */
    public String ensureEnvironmentId(String name) throws IOException, WTRestException {
        WTEnvironmentSchema schema = getEnvironmentByName(name);
        if (schema == null) {
            schema = createEnvironment(new WTEnvironmentEntity(name));
        }
        return schema.id;
    }

    public WTPaginationResponse<WTEnvironmentSchema> listEnvironments() throws IOException, WTRestException {
        return this.getApiClient().listEnvironments();
    }

    public WTEnvironmentSchema getEnvironmentByName(String name) throws IOException, WTRestException {
        return this.getApiClient().getEnvironmentByName(name);
    }

    public WTEnvironmentSchema deleteEnvironment(String id) throws IOException, WTRestException {
        return this.getApiClient().deleteEnvironment(id);
    }

    public WTEnvironmentSchema createEnvironment(WTEnvironmentEntity entity) throws IOException, WTRestException {
        return this.getApiClient().createEnvironment(entity);
    }
}
