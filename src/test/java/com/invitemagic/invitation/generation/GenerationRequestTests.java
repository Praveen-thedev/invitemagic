package com.invitemagic.invitation.generation;

import com.invitemagic.invitation.dto.CreateInvitationRequest;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDate;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class GenerationRequestTests {
    @Test void keysAreValidatedHashedAndMandatoryFlagIsEnforced() {
        String key=UUID.randomUUID().toString();
        String hash=GenerationRequest.keyHash(key,true);
        assertEquals(64,hash.length()); assertFalse(hash.contains(key));
        assertEquals(hash,GenerationRequest.keyHash(key.toUpperCase(),true));
        assertThrows(ResponseStatusException.class,()->GenerationRequest.keyHash(null,true));
        assertNotEquals(GenerationRequest.keyHash(null,false),GenerationRequest.keyHash(null,false));
    }
    @Test void meaningfulCanonicalFieldsDetermineFingerprint() {
        var a=new CreateInvitationRequest(null,null,"Riya","Arjun",LocalDate.of(2099,2,15),"Palace",null,"ROYAL_GOLD");
        var b=new CreateInvitationRequest("9876543210","Ignored"," Riya ","Arjun",a.weddingDate(),"Palace"," ","ROYAL_GOLD");
        assertEquals(GenerationRequest.of(a).fingerprint(),GenerationRequest.of(b).fingerprint());
        var c=new CreateInvitationRequest(null,null,"Riya","Arjun",a.weddingDate(),"Other venue",null,"ROYAL_GOLD");
        assertNotEquals(GenerationRequest.of(a).fingerprint(),GenerationRequest.of(c).fingerprint());
    }
}
