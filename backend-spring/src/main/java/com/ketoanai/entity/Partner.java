package com.ketoanai.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "partners")
public class Partner {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(unique = true, nullable = false)
    private String code;

    @Column(nullable = false)
    private String name;

    @Column(name = "partner_type", nullable = false)
    private String partnerType;

    @Column(name = "tax_code")
    private String taxCode;

    private String email;
    private String phone;
    private String address;

    @Column(name = "payment_terms_days", nullable = false)
    private int paymentTermsDays = 15;

    public Partner() {}

    public Partner(String code, String name, String partnerType, String taxCode, String email, String phone, String address, int paymentTermsDays) {
        this.code = code;
        this.name = name;
        this.partnerType = partnerType;
        this.taxCode = taxCode;
        this.email = email;
        this.phone = phone;
        this.address = address;
        this.paymentTermsDays = paymentTermsDays;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getPartnerType() { return partnerType; }
    public void setPartnerType(String partnerType) { this.partnerType = partnerType; }
    public String getTaxCode() { return taxCode; }
    public void setTaxCode(String taxCode) { this.taxCode = taxCode; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }
    public int getPaymentTermsDays() { return paymentTermsDays; }
    public void setPaymentTermsDays(int paymentTermsDays) { this.paymentTermsDays = paymentTermsDays; }
}
