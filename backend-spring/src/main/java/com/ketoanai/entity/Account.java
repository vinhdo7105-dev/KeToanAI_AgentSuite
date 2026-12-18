package com.ketoanai.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "accounts")
public class Account {
    @Id
    private String code;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String category;

    @Column(name = "normal_side", nullable = false)
    private String normalSide;

    @Column(name = "parent_code")
    private String parentCode;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    public Account() {}

    public Account(String code, String name, String category, String normalSide, String parentCode) {
        this.code = code;
        this.name = name;
        this.category = category;
        this.normalSide = normalSide;
        this.parentCode = parentCode;
        this.active = true;
    }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getNormalSide() { return normalSide; }
    public void setNormalSide(String normalSide) { this.normalSide = normalSide; }
    public String getParentCode() { return parentCode; }
    public void setParentCode(String parentCode) { this.parentCode = parentCode; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
}
