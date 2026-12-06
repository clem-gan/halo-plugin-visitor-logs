package dev.clem.visitorlogs.extension;

import dev.clem.visitorlogs.VisitorLogsPlugin;
import java.time.Instant;
import run.halo.app.extension.AbstractExtension;
import run.halo.app.extension.GVK;

@GVK(
    group = VisitorLogsPlugin.GROUP,
    version = VisitorLogsPlugin.VERSION,
    kind = "BlockedIp",
    plural = "blockedips",
    singular = "blockedip"
)
public class BlockedIp extends AbstractExtension {

    private BlockedIpSpec spec = new BlockedIpSpec();

    public BlockedIpSpec getSpec() {
        return spec;
    }

    public void setSpec(BlockedIpSpec spec) {
        this.spec = spec;
    }

    public static class BlockedIpSpec {
        private String ip;
        private String reason;
        private String city;
        private String deviceModel;
        private Instant blockedAt;

        public String getIp() {
            return ip;
        }

        public void setIp(String ip) {
            this.ip = ip;
        }

        public String getReason() {
            return reason;
        }

        public void setReason(String reason) {
            this.reason = reason;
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

        public Instant getBlockedAt() {
            return blockedAt;
        }

        public void setBlockedAt(Instant blockedAt) {
            this.blockedAt = blockedAt;
        }
    }
}
