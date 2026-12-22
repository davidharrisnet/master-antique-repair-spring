package net.davidharris.repair.domain;

import jakarta.persistence.*;

/** Legacy Customer. Legacy submit(Ticket) had no callers and is not ported. */
@Entity
@DiscriminatorValue("Customer")
public class Customer extends User {
}
