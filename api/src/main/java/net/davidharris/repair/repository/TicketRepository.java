package net.davidharris.repair.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import net.davidharris.repair.domain.Ticket;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Legacy TicketRepository. Notes on the queries:
 * - Contains() in SQL Server is case-insensitive and treats % and _ literally; locate(lower(), lower()) does the same here.
 * - Where legacy Included Comments (EF6 lazy loading), the comments and their users are fetched here.
 */
public interface TicketRepository extends JpaRepository<Ticket, Integer> {
    @Query("select t from Ticket t left join fetch t.user where t.state = net.davidharris.repair.domain.RepairState.COMPLETED and t.completedDate is not null order by t.completedDate")
    List<Ticket> getCompleted();

    @Query("select count(t) from Ticket t where t.submittedDate is not null and t.submittedDate >= :start and t.submittedDate < :end")
    int countCreatedBetween(@Param("start") LocalDateTime startInclusive, @Param("end") LocalDateTime endExclusive);

    @Query("select t from Ticket t left join fetch t.comments c left join fetch c.user left join fetch t.customer left join fetch t.user where t.id = :id")
    Optional<Ticket> getByIdWithCustomerAndUser(@Param("id") int id);

    @Query("select t from Ticket t where t.id = :ticketId and t.customer is not null and t.customer.id = :customerId")
    Optional<Ticket> getByIdForCustomer(@Param("ticketId") int ticketId, @Param("customerId") int customerId);

    @Query("select t from Ticket t where t.id = :ticketId and t.user is not null and t.user.id = :employeeId")
    Optional<Ticket> getByIdForEmployee(@Param("ticketId") int ticketId, @Param("employeeId") int employeeId);

    @Query("select t from Ticket t order by t.id")
    List<Ticket> getAllOrderedById();

    @Query("select t from Ticket t where t.user is null order by t.id")
    List<Ticket> getUnassigned();

    @Query("select t from Ticket t left join fetch t.customer where t.user is null order by t.id")
    List<Ticket> getUnassignedWithCustomer();

    @Query("select distinct t from Ticket t left join fetch t.comments c left join fetch c.user where t.customer is not null and t.customer.id = :customerId order by t.id desc")
    List<Ticket> getByCustomer(@Param("customerId") int customerId);

    @Query("select distinct t from Ticket t left join fetch t.comments c left join fetch c.user where t.user is not null and t.user.id = :employeeId order by t.id")
    List<Ticket> getByEmployee(@Param("employeeId") int employeeId);

    @Query("select t from Ticket t left join fetch t.customer where locate(lower(:text), lower(t.description)) > 0")
    List<Ticket> searchByDescriptionContains(@Param("text") String text);
}
