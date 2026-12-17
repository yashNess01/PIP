package com.company.catalogsync.config;

import com.company.catalogsync.secrets.SecretsProvider;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.actuate.info.Info;
import org.springframework.boot.actuate.info.InfoContributor;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * /actuator/info shows which implementation sits behind each abstraction (storage, secrets, alerts, email),
 * so a reviewer can see that the same build runs locally and on AWS by configuration only. No secret values.
 */
@Component
@RequiredArgsConstructor
public class RuntimeInfoContributor implements InfoContributor {

    private final CatalogSyncProperties props;
    private final SecretsProvider secrets;

    @Override
    public void contribute(Info.Builder builder) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("instanceId", props.instanceId());
        m.put("market", props.market().country() + "/" + props.market().currency() + "/" + props.market().timezone());
        m.put("storage", props.storage().type().name());
        m.put("secretsProvider", secrets.describe());
        m.put("notificationPublisher", props.notifications().publisher().name());
        m.put("emailDelivery", props.notifications().emailDelivery().name());
        m.put("folderMode", props.folder().mode().name());
        m.put("nightlyCron", props.schedule().nightlyCron() + " " + props.market().timezone());
        builder.withDetail("catalogSync", m);
    }
}
