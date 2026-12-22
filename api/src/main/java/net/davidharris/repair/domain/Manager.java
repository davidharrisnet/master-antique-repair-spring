package net.davidharris.repair.domain;

import jakarta.persistence.*;

/** Legacy Manager. Its three query helpers had no callers and are not ported. */
@Entity
@DiscriminatorValue("Manager")
public class Manager extends User {
}
