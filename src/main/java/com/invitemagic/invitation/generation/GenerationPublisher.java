package com.invitemagic.invitation.generation;

import org.springframework.stereotype.Component;

/** The return boundary is after transaction B commits; useful for reconciling lost commit acknowledgements. */
@Component
public class GenerationPublisher {
    private final GenerationTransactions transactions;
    public GenerationPublisher(GenerationTransactions transactions) { this.transactions=transactions; }
    public GenerationTransactions.Snapshot publish(Long customer,GenerationTransactions.Snapshot claim,GenerationFiles.Pair files) {
        return transactions.publish(customer,claim,files.png(),files.pdf());
    }
}
