package dev.clem.visitorlogs.extension;

import dev.clem.visitorlogs.VisitorLogsPlugin;
import java.time.Instant;
import run.halo.app.extension.AbstractExtension;
import run.halo.app.extension.GVK;

@GVK(
    group = VisitorLogsPlugin.GROUP,
    version = VisitorLogsPlugin.VERSION,
    kind = "VisitorRecord",
    plural = "visitorrecords",
    singular = "visitorrecord"
)
public class VisitorRecord extends AbstractExtension {

    private VisitorRecordSpec spec = new VisitorRecordSpec();

    public VisitorRecordSpec getSpec() {
        return spec;
    }

    public void setSpec(VisitorRecordSpec spec) {
        this.spec = spec;
    }

    public static class VisitorRecordSpec {
        private String ip;
        private Instant visitedAt;
        private String country;
        private String region;
        private String city;
        private String isp;
        private String deviceModel;
        private String os;
        private String browser;
        private String path;
        private String userAgent;
        private String source;
        private boolean bot;
        private String visitorId;
        private String screen;

        public String getIp() {
            return ip;
        }

        public void setIp(String ip) {
            this.ip = ip;
        }

        public Instant getVisitedAt() {
            return visitedAt;
        }

        public void setVisitedAt(Instant visitedAt) {
            this.visitedAt = visitedAt;
        }

        public String getCountry() {
            return country;
        }

        public void setCountry(String country) {
            this.country = country;
        }

        public String getRegion() {
            return region;
        }

        public void setRegion(String region) {
            this.region = region;
        }

        public String getCity() {
            return city;
        }

        public void setCity(String city) {
            this.city = city;
        }

        public String getIsp() {
            return isp;
        }

        public void setIsp(String isp) {
            this.isp = isp;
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

        public String getPath() {
            return path;
        }

        public void setPath(String path) {
            this.path = path;
        }

        public String getUserAgent() {
            return userAgent;
        }

        public void setUserAgent(String userAgent) {
            this.userAgent = userAgent;
        }

        public String getSource() {
            return source;
        }

        public void setSource(String source) {
            this.source = source;
        }

        public boolean isBot() {
            return bot;
        }

        public void setBot(boolean bot) {
            this.bot = bot;
        }

        public String getVisitorId() {
            return visitorId;
        }

        public void setVisitorId(String visitorId) {
            this.visitorId = visitorId;
        }

        public String getScreen() {
            return screen;
        }

        public void setScreen(String screen) {
            this.screen = screen;
        }
    }
}
