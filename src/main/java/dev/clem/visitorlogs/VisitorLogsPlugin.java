package dev.clem.visitorlogs;

import dev.clem.visitorlogs.extension.BlockedIp;
import dev.clem.visitorlogs.extension.VisitorRecord;
import dev.clem.visitorlogs.service.BlockedIpService;
import org.springframework.stereotype.Component;
import run.halo.app.extension.Scheme;
import run.halo.app.extension.SchemeManager;
import run.halo.app.plugin.BasePlugin;
import run.halo.app.plugin.PluginContext;

@Component
public class VisitorLogsPlugin extends BasePlugin {

    public static final String GROUP = "visitorlogs.clem.dev";
    public static final String VERSION = "v1alpha1";

    private final SchemeManager schemeManager;
    private final BlockedIpService blockedIpService;

    public VisitorLogsPlugin(PluginContext pluginContext, SchemeManager schemeManager,
                             BlockedIpService blockedIpService) {
        super(pluginContext);
        this.schemeManager = schemeManager;
        this.blockedIpService = blockedIpService;
    }

    @Override
    public void start() {
        schemeManager.register(VisitorRecord.class);
        schemeManager.register(BlockedIp.class);
        blockedIpService.loadCache();
    }

    @Override
    public void stop() {
        blockedIpService.clearCache();
        schemeManager.unregister(Scheme.buildFromType(BlockedIp.class));
        schemeManager.unregister(Scheme.buildFromType(VisitorRecord.class));
    }
}
