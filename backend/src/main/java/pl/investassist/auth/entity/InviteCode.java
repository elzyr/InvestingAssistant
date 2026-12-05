package pl.investassist.auth.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;

@Entity
@Table(name = "invite_codes")
public class InviteCode {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(unique = true, nullable = false, length = 128)
  private String code;

  @CreationTimestamp
  @Column(nullable = false, updatable = false)
  private LocalDateTime createdAt;

  private LocalDateTime usedAt;

  private UUID usedByUserId;

  public InviteCode() {}

  public InviteCode(String code) {
    this.code = code;
  }

  public UUID getId() {
    return id;
  }

  public String getCode() {
    return code;
  }

  public LocalDateTime getCreatedAt() {
    return createdAt;
  }

  public LocalDateTime getUsedAt() {
    return usedAt;
  }

  public UUID getUsedByUserId() {
    return usedByUserId;
  }
}
