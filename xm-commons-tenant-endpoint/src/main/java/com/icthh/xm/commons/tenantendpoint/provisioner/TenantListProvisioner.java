package com.icthh.xm.commons.tenantendpoint.provisioner;

import com.icthh.xm.commons.config.client.repository.TenantListRepository;
import com.icthh.xm.commons.gen.model.Tenant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class TenantListProvisioner implements TenantProvisioner {

    private final TenantListRepository tenantListRepository;

    @Value("${application.tenant.config-read-only:false}")
    private boolean configReadOnly;

    @Override
    public void createTenant(Tenant tenant) {
        withWritableConfig(tenant.getTenantKey(), () -> tenantListRepository.addTenant(tenant.getTenantKey()));
    }

    @Override
    public void manageTenant(String tenantKey, String state) {
        withWritableConfig(tenantKey, () -> tenantListRepository.updateTenant(tenantKey, state));
    }

    @Override
    public void deleteTenant(String tenantKey) {
        withWritableConfig(tenantKey, () -> tenantListRepository.deleteTenant(tenantKey));
    }

    private void withWritableConfig(String tenantKey, Runnable runnable) {
        if (configReadOnly) {
            log.info("Skip tenants list update as config is read-only. tenant: {}", tenantKey);
        } else {
            runnable.run();
        }
    }
}
