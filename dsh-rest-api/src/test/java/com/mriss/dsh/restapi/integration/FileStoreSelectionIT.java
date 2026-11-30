package com.mriss.dsh.restapi.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.mriss.dsh.data.storage.FileStorageService;
import com.mriss.dsh.data.storage.local.LocalFileStorageService;
import com.mriss.dsh.restapi.DshRestApplication;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.NestedExceptionUtils;

/**
 * Which {@link FileStorageService} the application runs with, by {@code dsh.file-store} (ADR-003,
 * section 3). Starts the application as {@code main} does, once per case, with the {@code test}
 * profile as an argument: {@code @ActiveProfiles} does not reach a {@link SpringApplicationBuilder},
 * and an argument outranks a profile leaked from the environment (#140).
 */
public class FileStoreSelectionIT {

    private ConfigurableApplicationContext context;

    /** Closes the context the test started, if it started one. */
    @AfterEach
    public void tearDown() {
        if (context != null) {
            context.close();
        }
    }

    @Test
    public void startup_whenFileStoreKeyAbsent_shouldUseTheLocalStore() {
        context = start();

        assertThat(context.getEnvironment().containsProperty("dsh.file-store"))
                .as("dsh.file-store must be absent, or this case does not exercise matchIfMissing")
                .isFalse();
        assertOnlyStoreIsLocal();
    }

    @Test
    public void startup_whenFileStoreIsLocal_shouldUseTheLocalStore() {
        context = start("--dsh.file-store=local");

        assertOnlyStoreIsLocal();
    }

    @Test
    public void startup_whenFileStoreMatchesNoStore_shouldFail() {
        Throwable thrown = catchThrowable(() -> context = start("--dsh.file-store=gcs"));

        assertThat(thrown).as("the startup must fail").isNotNull();
        Throwable cause = NestedExceptionUtils.getMostSpecificCause(thrown);
        assertThat(cause).isInstanceOf(NoSuchBeanDefinitionException.class);
        assertThat(((NoSuchBeanDefinitionException) cause).getBeanType()).isEqualTo(FileStorageService.class);
    }

    private void assertOnlyStoreIsLocal() {
        Map<String, FileStorageService> stores = context.getBeansOfType(FileStorageService.class);
        assertThat(stores).hasSize(1);
        assertThat(stores.values().iterator().next()).isInstanceOf(LocalFileStorageService.class);
    }

    private static ConfigurableApplicationContext start(String... arguments) {
        String[] all = new String[arguments.length + 2];
        all[0] = "--server.port=0";
        all[1] = "--spring.profiles.active=test";
        System.arraycopy(arguments, 0, all, 2, arguments.length);
        return new SpringApplicationBuilder(DshRestApplication.class).run(all);
    }
}
