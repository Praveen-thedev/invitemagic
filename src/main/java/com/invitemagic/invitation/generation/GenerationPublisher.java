package com.invitemagic.invitation.generation;

import org.springframework.stereotype.Component;
import com.invitemagic.storage.AssetPublication;
import java.io.UncheckedIOException;

/** The return boundary is after transaction B commits; useful for reconciling lost commit acknowledgements. */
@Component
public class GenerationPublisher {
    private final GenerationTransactions transactions;
    private final AssetPublication assets;
    public GenerationPublisher(GenerationTransactions transactions,AssetPublication assets) { this.transactions=transactions;this.assets=assets; }
    public GenerationTransactions.Snapshot publish(Long customer,GenerationTransactions.Snapshot claim,GenerationFiles.Pair files) {
        try{assets.prepare(claim.invitationId(),customer,claim.operationId(),GenerationFiles.versionOf(files.png().getParent()),files.png(),files.pdf());}
        catch(java.io.IOException e){throw new UncheckedIOException("Asset storage publication failed",e);}
        return transactions.publish(customer,claim,files.png(),files.pdf());
    }
}
