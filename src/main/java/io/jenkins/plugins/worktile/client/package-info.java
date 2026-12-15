/**
 * Low-level PingCode Open API access (HTTP + resource clients).
 *
 * <p>{@link io.jenkins.plugins.worktile.service.PCApiClient} implements the resource clients;
 * {@link io.jenkins.plugins.worktile.client.ApiConnection} owns HTTP. Facades must not call this
 * layer directly—use {@code sync} / {@code PCService}.
 */
package io.jenkins.plugins.worktile.client;
