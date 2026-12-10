package dev.clem.visitorlogs.extension;

import dev.clem.visitorlogs.VisitorLogsPlugin;
import java.time.Instant;
import run.halo.app.extension.AbstractExtension;
import run.halo.app.extension.GVK;

@GVK(
    group = VisitorLogsPlugin.GROUP,
    version = VisitorLogsPlugin.VERSION,
    kind = "BlockedVisitor",
    plural = "blockedvisitors",
    singular = "blockedvisitor"
)
public class BlockedVisitor extends AbstractExtension {

    private BlockedVisitorSpec spec = new BlockedVisitorSpec();

    public BlockedVisitorSpec getSpec() {
        return spec;
    }

    public void setSpec(BlockedVisitorSpec spec) {
        this.spec = spec;
    }

    public static class BlockedVisitorSpec {
        private String visitorId;
        private String reason;
        private String lastIp;
        private String city;
        private String deviceModel;
        private String os;
        private String browser;
        private String screen;
        private Instant blockedAt;

        public String getVisitorId() {
            return visitorId;
        }

        public void setVisitorId(String visitorId) {
            this.visitorId = visitorId;
        }

        public String getReason() {
            return reason;
        }

        public void setReason(String reason) {
            this.reason = reason;
        }

        public String getLastIp() {
            return lastIp;
        }

        public void setLastIp(String lastIp) {
            this.lastIp = lastIp;
        }

        public String getCity() {
            return city;
        }

        public void setCity(String city) {
            this.city = city;
        }

        public String getDeviceModel() {
            return deviceModel;
        }

        public void setDeviceModel(String deviceModel) {
            this.deviceModel = deviceModel;
        }

        public String getOs() {
            return os;
        }

        public void setOs(String os) {
            this.os = os;
        }

        public String getBrowser() {
            return browser;
        }

        public void setBrowser(String browser) {
            this.browser = browser;
        }

        public String getScreen() {
            return screen;
        }

        public void setScreen(String screen) {
            this.screen = screen;
        }

        public Instant getBlockedAt() {
            return blockedAt;
        }

        public void setBlockedAt(Instant blockedAt) {
            this.blockedAt = blockedAt;
        }
    }
}
