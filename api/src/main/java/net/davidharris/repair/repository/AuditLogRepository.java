package net.davidharris.repair.repository;

import java.util.List;
import net.davidharris.repair.domain.AuditLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Legacy AuditLogRepository. The audit log is append-only: nothing here updates or deletes. */
public interface AuditLogRepository extends JpaRepository<AuditLog, Integer> {
    @Query("select a from AuditLog a join fetch a.user where a.entityId = :entityId order by a.timestamp desc")
    List<AuditLog> getAllForEntity(@Param("entityId") int entityId);

    @Query("select a from AuditLog a join fetch a.user order by a.timestamp desc")
    List<AuditLog> getAllLogs();

    /** Legacy GetAll(int? entityIdFilter). */
    default List<AuditLog> getAll(Integer entityIdFilter) {
        return entityIdFilter != null ? getAllForEntity(entityIdFilter) : getAllLogs();
    }
}
