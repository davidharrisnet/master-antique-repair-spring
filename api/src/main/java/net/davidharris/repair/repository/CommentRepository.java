package net.davidharris.repair.repository;

import java.time.LocalDateTime;
import java.util.List;
import net.davidharris.repair.domain.Comment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Legacy CommentRepository. Ordered by id, which legacy left to the database. */
public interface CommentRepository extends JpaRepository<Comment, Integer> {
    @Query("select c from Comment c join fetch c.user join fetch c.ticket where c.createdAt >= :start and c.createdAt < :end order by c.id")
    List<Comment> getBetween(@Param("start") LocalDateTime startInclusive, @Param("end") LocalDateTime endExclusive);

    @Query("select c from Comment c join fetch c.user where locate(lower(:text), lower(c.text)) > 0 order by c.id")
    List<Comment> searchByTextContains(@Param("text") String text);
}
