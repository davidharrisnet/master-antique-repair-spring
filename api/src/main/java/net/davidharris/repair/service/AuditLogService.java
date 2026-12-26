package net.davidharris.repair.service;

import java.util.List;
import net.davidharris.repair.domain.*;
import net.davidharris.repair.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class AuditLogService {
    private final AuditLogRepository auditLogs;
    private final CommentRepository comments;

    public AuditLogService(AuditLogRepository auditLogs, CommentRepository comments) {
        this.auditLogs = auditLogs;
        this.comments = comments;
    }

    public List<AuditLog> getLogs(Integer entityIdFilter) { return auditLogs.getAll(entityIdFilter); }

    public Integer getTicketIdForComment(int commentId) {
        return comments.findById(commentId).map(c -> c.getTicket().getId()).orElse(null);
    }
}
