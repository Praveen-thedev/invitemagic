package com.invitemagic.auth;

import com.invitemagic.customer.Customer;
import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "user_accounts")
public class UserAccount {
    public enum Role { CUSTOMER, ADMIN }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "login_identifier", nullable = false, unique = true, length = 190)
    private String loginIdentifier;
    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20)
    private Role role = Role.CUSTOMER;
    @Column(nullable = false)
    private boolean enabled = true;
    @Column(nullable = false)
    private boolean locked;
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false, unique = true)
    private Customer customer;
    @Column(name = "created_at", insertable = false, updatable = false)
    private LocalDateTime createdAt;

    protected UserAccount() {}
    public UserAccount(String loginIdentifier, String passwordHash, Customer customer) {
        this.loginIdentifier = loginIdentifier;
        this.passwordHash = passwordHash;
        this.customer = customer;
    }
    public Long getId() { return id; }
    public String getLoginIdentifier() { return loginIdentifier; }
    public String getPasswordHash() { return passwordHash; }
    public Role getRole() { return role; }
    public boolean isEnabled() { return enabled; }
    public boolean isLocked() { return locked; }
    public Customer getCustomer() { return customer; }
}
