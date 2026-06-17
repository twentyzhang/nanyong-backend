package com.nanyong.common.api;

import java.util.List;

/** 统一分页响应（见 dev-rules.md 分页格式）：records/total/size/current/pages。 */
public class PageResult<T> {
    private List<T> records;
    private long total;
    private int size;
    private int current;
    private int pages;

    public PageResult() {
    }

    public PageResult(List<T> records, long total, int size, int current, int pages) {
        this.records = records;
        this.total = total;
        this.size = size;
        this.current = current;
        this.pages = pages;
    }

    /** 由记录、总数、当前页、每页大小构造，自动计算总页数。 */
    public static <T> PageResult<T> of(List<T> records, long total, int current, int size) {
        int pages = size <= 0 ? 0 : (int) ((total + size - 1) / size);
        return new PageResult<>(records, total, size, current, pages);
    }

    public List<T> getRecords() { return records; }
    public void setRecords(List<T> records) { this.records = records; }
    public long getTotal() { return total; }
    public void setTotal(long total) { this.total = total; }
    public int getSize() { return size; }
    public void setSize(int size) { this.size = size; }
    public int getCurrent() { return current; }
    public void setCurrent(int current) { this.current = current; }
    public int getPages() { return pages; }
    public void setPages(int pages) { this.pages = pages; }
}
