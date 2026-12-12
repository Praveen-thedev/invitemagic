package com.invitemagic.billing;

import com.invitemagic.InvitemagicApplication;
import com.invitemagic.database.DisposableMysql;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

@TestConfiguration(proxyBeanMethods=false)
public class BillingFixture {
    @Bean FakePaymentGateway fakePaymentGateway() { return new FakePaymentGateway(); }

    public static void main(String[] args) throws Exception {
        // The CLI fixture can only point at a repository-verified disposable MySQL server.
        try(var ignored=DisposableMysql.open(System.getenv("SPRING_DATASOURCE_URL"))) {
            // A successful open validates the isolated loopback server and its actual data directory.
        }
        var app=new SpringApplication(InvitemagicApplication.class,BillingFixture.class);
        app.run(args);
    }
}

