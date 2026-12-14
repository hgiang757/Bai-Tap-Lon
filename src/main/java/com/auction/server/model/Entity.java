package com.auction.server.model;

import java.io.Serializable;
import java.util.Objects;

/** Lớp cơ sở chứa mã định danh và tên của thực thể. */
public abstract class Entity implements Serializable {
  private static final long serialVersionUID = 1L;

  private final String id;
  private String name;

  /** Mã định danh dùng chung cho tra cứu trong RAM và tham chiếu trong file. */
  protected Entity(String id, String name) {
    this.id = Objects.requireNonNull(id);
    this.name = name;
  }

  public String getId() {
    return id;
  }

  public String getName() {
    return name;
  }

  /** Lớp con kiểm tra dữ liệu trước khi đổi tên. */
  protected void setName(String name) {
    this.name = name;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    Entity entity = (Entity) o;
    return Objects.equals(id, entity.id);
  }

  @Override
  public int hashCode() {
    return Objects.hash(id);
  }
}
