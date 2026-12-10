package dev.clem.visitorlogs;

import dev.clem.visitorlogs.extension.BlockedIp;
import dev.clem.visitorlogs.extension.BlockedVisitor;
import dev.clem.visitorlogs.extension.VisitorRecord;
import dev.clem.visitorlogs.service.BlockedIpService;
import dev.clem.visitorlogs.service.BlockedVisitorService;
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
    private final BlockedVisitorService blockedVisitorService;

    public VisitorLogsPlugin(PluginContext pluginContext, SchemeManager schemeManager,
                             BlockedIpService blockedIpService,
                             BlockedVisitorService blockedVisitorService) {
        super(pluginContext);
        this.schemeManager = schemeManager;
        this.blockedIpService = blockedIpService;
        this.blockedVisitorService = blockedVisitorService;
    }

    @Override
    public void start() {
        schemeManager.register(VisitorRecord.class);
        schemeManager.register(BlockedIp.class);
        schemeManager.register(BlockedVisitor.class);
        blockedIpService.loadCache();
        blockedVisitorService.loadCache();
    }

    @Override
    public void stop() {
        blockedVisitorService.clearCache();
        blockedIpService.clearCache();
        schemeManager.unregister(Scheme.buildFromType(BlockedVisitor.class));
        schemeManager.unregister(Scheme.buildFromType(BlockedIp.class));
        schemeManager.unregister(Scheme.buildFromType(VisitorRecord.class));
    }
}
