package com.invitemagic.storage;

import jakarta.persistence.*;
import java.time.Instant;

@Entity @Table(name="asset_maintenance_audit")
public class AssetMaintenanceAudit {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="version_id",nullable=false,length=36) private String version;
    @Column(nullable=false,length=30) private String action;
    @Column(name="approval_reference",nullable=false,length=100) private String approval;
    @Column(name="bytes_reclaimed",nullable=false) private long bytes;
    @Column(name="created_at",nullable=false) private Instant createdAt;
    protected AssetMaintenanceAudit(){}
    AssetMaintenanceAudit(String version,String action,String approval,long bytes,Instant now){this.version=version;this.action=action;this.approval=approval;this.bytes=bytes;createdAt=now;}
}
