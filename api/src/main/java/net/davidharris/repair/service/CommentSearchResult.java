package net.davidharris.repair.service;

import java.time.LocalDateTime;

public record CommentSearchResult(String type, String text, String authorName, LocalDateTime posted, int ticketId) {
}
