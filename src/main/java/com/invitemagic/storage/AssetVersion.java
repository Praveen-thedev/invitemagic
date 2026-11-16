package com.invitemagic.storage;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name="invitation_asset_versions")
public class AssetVersion {
    @Id @Column(length=36) private String id;
    @Column(name="invitation_id") private Long invitationId;
    @Column(name="customer_id") private Long customerId;
    @Column(name="generation_operation_id") private Long generationOperationId;
    @Column(nullable=false,length=20) private String state;
    @Column(name="reserved_bytes",nullable=false) private long reservedBytes;
    @Column(name="png_length") private Long pngLength;
    @Column(name="pdf_length") private Long pdfLength;
    @Column(name="png_sha256",length=64) private String pngSha;
    @Column(name="pdf_sha256",length=64) private String pdfSha;
    @Column(name="source_directory",length=500) private String sourceDirectory;
    @Column(name="created_at",nullable=false) private Instant createdAt;
    @Column(name="retired_at") private Instant retiredAt;
    protected AssetVersion(){}
    AssetVersion(String id,Long invitation,Long customer,Long operation,long reserved,String source,Instant now){
        this.id=id;invitationId=invitation;customerId=customer;generationOperationId=operation;reservedBytes=reserved;sourceDirectory=source;
        createdAt=now;state="PREPARING";
    }
    void stored(AssetMetadata png,AssetMetadata pdf){
        if(state.equals("DELETING")||state.equals("DELETED"))throw new IllegalStateException("Deleted asset version cannot be restored in place");
        if(pngLength!=null&&(!pngSha.equals(png.sha256())||!pdfSha.equals(pdf.sha256())||pngLength!=png.length()||pdfLength!=pdf.length()))throw new IllegalStateException("Immutable version metadata conflict");
        pngLength=png.length();pdfLength=pdf.length();pngSha=png.sha256();pdfSha=pdf.sha256();
    }
    void published(AssetMetadata png,AssetMetadata pdf){stored(png,pdf);state="PUBLISHED";retiredAt=null;}
    void preparing(){state="PREPARING";retiredAt=null;}
    void retired(Instant now){state="RETIRED";retiredAt=now;}
    void deleting(){state="DELETING";}
    void deleted(){state="DELETED";}
    public AssetMetadata metadata(AssetKind kind){
        if(pngLength==null||pdfLength==null)throw new IllegalStateException("Asset metadata is incomplete");
        return new AssetMetadata(AssetKey.of(id,kind),id,kind,kind==AssetKind.PNG?pngLength:pdfLength,kind==AssetKind.PNG?pngSha:pdfSha);
    }
    public String getId(){return id;} public Long getInvitationId(){return invitationId;} public Long getCustomerId(){return customerId;}
    public Long getGenerationOperationId(){return generationOperationId;} public String getState(){return state;}
    public long getReservedBytes(){return reservedBytes;} public String getSourceDirectory(){return sourceDirectory;}
    public Instant getCreatedAt(){return createdAt;} public Instant getRetiredAt(){return retiredAt;}
}
