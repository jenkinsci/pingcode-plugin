package io.jenkins.plugins.worktile.model;

public class WTPaginationResponse<T> {
  public Integer pageIndex;
  public Integer pageSize;
  public Integer total;
  private T[] values;

  public WTPaginationResponse() {
    this.values = emptyValues();
  }

  @SuppressWarnings("unchecked")
  private static <E> E[] emptyValues() {
    return (E[]) new Object[0];
  }

  public T firstValue() {
    return values == null || values.length == 0 ? null : values[0];
  }
}
