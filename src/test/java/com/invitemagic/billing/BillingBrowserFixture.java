package com.invitemagic.billing;

import com.invitemagic.AuthTestInitializer;
import com.invitemagic.InvitemagicApplication;
import com.invitemagic.database.DisposableMysql;
import java.nio.file.Files;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Explicit disposable browser fixture. The packaged application never contains this gateway. */
public class BillingBrowserFixture {
    @TestConfiguration(proxyBeanMethods = false)
    static class BrowserGateway {
        @Bean @Primary FakePaymentGateway fakePaymentGateway() { return new FakePaymentGateway(true); }
    }

    public static void main(String[] args) throws Exception {
        String url = DisposableMysql.sourceUrl();
        try (var connection = DisposableMysql.open(url)) {
            var root = Files.createTempDirectory("invitemagic-billing-browser-").toString();
            var application = new SpringApplication(InvitemagicApplication.class, BrowserGateway.class);
            application.run("--spring.datasource.url=" + url, "--spring.datasource.hikari.jdbc-url=" + url,
                    "--spring.datasource.username=" + DisposableMysql.user(), "--spring.datasource.hikari.username=" + DisposableMysql.user(),
                    "--spring.datasource.password=", "--spring.datasource.hikari.password=",
                    "--app.security.jwt.secret=" + AuthTestInitializer.KEY, "--server.address=127.0.0.1", "--server.port=18105",
                    "--app.storage.location=" + root, "--app.assets.root=" + root, "--app.assets.legacy-root=" + root,
                    "--app.billing.mode=test", "--app.billing.checkout-enabled=true",
                    "--app.billing.package-version=1", "--app.billing.essential-paise=29900",
                    "--app.billing.premium-paise=79900", "--app.billing.royal-paise=149900", "--app.billing.royal-hosting-days=30",
                    "--app.billing.key-id=rzp_test_Fixture", "--app.billing.key-secret=" + FakePaymentGateway.KEY_SECRET,
                    "--app.billing.webhook-secret=" + FakePaymentGateway.WEBHOOK_SECRET, "--spring.flyway.enabled=false",
                    "--app.billing.reconcile-interval-ms=1000", "--app.billing.reconcile-initial-ms=1000");
        }
    }
}
