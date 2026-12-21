package io.jenkins.plugins.worktile.model;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class WTEntitySerializationTest {

    private final Gson gson =
            new GsonBuilder()
                    .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
                    .create();

    @Test
    public void buildEntityUsesWorkitemIdentifiersForApiV2() {
        WTBuildEntity entity = new WTBuildEntity();
        entity.workItemIdentifiers = new String[] {"FLW-24923"};

        JsonObject json = gson.toJsonTree(entity).getAsJsonObject();
        assertTrue(json.has("workitem_identifiers"));
        assertFalse(json.has("work_item_identifiers"));
        assertEquals("FLW-24923", json.getAsJsonArray("workitem_identifiers").get(0).getAsString());
    }

    @Test
    public void deployEntityUsesWorkitemIdentifiersForApiV2() {
        WTDeployEntity entity = new WTDeployEntity();
        entity.workItemIdentifiers = new String[] {"FLW-24923"};

        JsonObject json = gson.toJsonTree(entity).getAsJsonObject();
        assertTrue(json.has("workitem_identifiers"));
        assertFalse(json.has("work_item_identifiers"));
        assertEquals("FLW-24923", json.getAsJsonArray("workitem_identifiers").get(0).getAsString());
    }

    @Test
    public void deployEntityOmitsBlankReleaseUrl() {
        WTDeployEntity entity = new WTDeployEntity();
        entity.releaseUrl = WTDeployEntity.optionalReleaseUrl("");

        JsonObject json = gson.toJsonTree(entity).getAsJsonObject();
        assertFalse(json.has("release_url"));
        assertEquals(null, WTDeployEntity.optionalReleaseUrl(null));
        assertEquals(null, WTDeployEntity.optionalReleaseUrl("   "));
        assertEquals("https://example.com/release", WTDeployEntity.optionalReleaseUrl(" https://example.com/release "));
    }

    @Test
    public void deployEntityKeepsReleaseUrlWhenPresent() {
        WTDeployEntity entity = new WTDeployEntity();
        entity.releaseUrl = WTDeployEntity.optionalReleaseUrl("https://example.com/release");

        JsonObject json = gson.toJsonTree(entity).getAsJsonObject();
        assertEquals("https://example.com/release", json.get("release_url").getAsString());
    }

    @Test
    public void paginationResponseReadsPrivateValues() {
        WTPaginationResponse<WTEnvironmentSchema> response =
                gson.fromJson(
                        "{\"page_index\":0,\"values\":[{\"name\":\"accept-24911\"}]}",
                        new TypeToken<WTPaginationResponse<WTEnvironmentSchema>>() {}.getType());
        assertEquals("accept-24911", response.firstValue().name);

        WTPaginationResponse<WTEnvironmentSchema> empty =
                gson.fromJson(
                        "{\"values\":[]}",
                        new TypeToken<WTPaginationResponse<WTEnvironmentSchema>>() {}.getType());
        assertNull(empty.firstValue());
    }
}
