package com.ketoanai.service;

import com.ketoanai.exception.AccountingException;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;

@Component
public class XmlEinvoiceParser {

    public static final String REFERENCE_DATE_STR = "2026-12-18";

    public Map<String, Object> parse(String xmlText) {
        try {
            String cleanXml = xmlText.replaceAll("\\sxmlns(:\\w+)?=\"[^\"]+\"", "");
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setExpandEntityReferences(false);
            Document doc = factory.newDocumentBuilder()
                    .parse(new ByteArrayInputStream(cleanXml.getBytes(StandardCharsets.UTF_8)));
            doc.getDocumentElement().normalize();

            Element dl = firstElement(doc.getDocumentElement(), "DLHDon");
            if (dl == null) dl = doc.getDocumentElement();

            Element ttChung = firstChild(dl, "TTChung");
            Element ndHDon = firstChild(dl, "NDHDon");
            if (ndHDon == null) ndHDon = dl;

            Element nBan = firstChild(ndHDon, "NBan");
            Element nMua = firstChild(ndHDon, "NMua");
            Element tToan = firstChild(ndHDon, "TToan");

            String invoiceNo = childText(ttChung, "SHDon", "XML-0001");
            String series = childText(ttChung, "KHHDon", "1C26TXX");
            String rawDate = childText(ttChung, "NLap", REFERENCE_DATE_STR);
            String invDate = rawDate.length() >= 10 ? rawDate.substring(0, 10) : REFERENCE_DATE_STR;
            String payMethodRaw = normalize(childText(ttChung, "HTTToan", "TM/CK"));
            String payMethod = (payMethodRaw.equals("tm") || payMethodRaw.equals("tien mat")) ? "CASH" : "BANK_TRANSFER";

            String sellerName = childText(nBan, "Ten", "Nhà cung cấp (XML)");
            String sellerTax = childText(nBan, "MST", "");
            String buyerName = childText(nMua, "Ten", "");
            String buyerTax = childText(nMua, "MST", "");

            String direction = "0108923456".equals(sellerTax) ? "OUTBOUND" : "INBOUND";
            String partnerName = "OUTBOUND".equals(direction) ? buyerName : sellerName;
            String partnerTax = "OUTBOUND".equals(direction) ? buyerTax : sellerTax;

            List<Map<String, Object>> items = new ArrayList<>();
            List<Double> vatRates = new ArrayList<>();
            NodeList itemNodes = ndHDon.getElementsByTagName("HHDVu");
            for (int i = 0; i < itemNodes.getLength(); i++) {
                Element el = (Element) itemNodes.item(i);
                String name = childText(el, "THHDVu", "Hàng hóa/dịch vụ");
                double qty = parseDoubleSafe(childText(el, "SLuong", "1"), 1.0);
                double unitPrice = parseDoubleSafe(childText(el, "DGia", "0"), 0.0);
                double amount = parseDoubleSafe(childText(el, "ThTien", String.valueOf(qty * unitPrice)), 0.0);
                String tsuat = childText(el, "TSuat", "8%").replace("%", "").trim();
                double rate = parseDoubleSafe(tsuat, 0.0);
                vatRates.add(rate);

                Map<String, Object> item = new LinkedHashMap<>();
                item.put("name", name);
                item.put("qty", qty);
                item.put("unit_price", unitPrice);
                item.put("amount", amount);
                item.put("vat_rate", rate);
                items.add(item);
            }

            double subtotal = parseDoubleSafe(childText(tToan, "TgTCThue", "0"), 0.0);
            double vatAmount = parseDoubleSafe(childText(tToan, "TgTThue", "0"), 0.0);
            double totalAmount = parseDoubleSafe(childText(tToan, "TgTTTBSo", "0"), 0.0);

            if (subtotal == 0.0 && !items.isEmpty()) {
                subtotal = items.stream().mapToDouble(m -> ((Number) m.get("amount")).doubleValue()).sum();
            }
            double dominantRate = !vatRates.isEmpty()
                    ? vatRates.get(0)
                    : (subtotal > 0 ? Math.round(vatAmount / subtotal * 1000.0) / 10.0 : 8.0);
            if (totalAmount == 0.0) {
                totalAmount = subtotal + vatAmount;
            }

            Map<String, Object> out = new LinkedHashMap<>();
            out.put("invoice_no", invoiceNo);
            out.put("invoice_series", series);
            out.put("invoice_date", invDate);
            out.put("direction", direction);
            out.put("partner_name", partnerName);
            out.put("partner_tax_code", partnerTax);
            out.put("payment_method", payMethod);
            out.put("subtotal", Math.round(subtotal));
            out.put("vat_rate", dominantRate);
            out.put("vat_amount", Math.round(vatAmount));
            out.put("total_amount", Math.round(totalAmount));
            out.put("items", items);
            out.put("source", "XML");
            return out;
        } catch (Exception ex) {
            throw new AccountingException("Không thể đọc XML Hóa đơn điện tử TT78: " + ex.getMessage());
        }
    }

    private Element firstElement(Element root, String tag) {
        NodeList list = root.getElementsByTagName(tag);
        return list.getLength() > 0 ? (Element) list.item(0) : null;
    }

    private Element firstChild(Element parent, String tag) {
        if (parent == null) return null;
        NodeList list = parent.getElementsByTagName(tag);
        return list.getLength() > 0 ? (Element) list.item(0) : null;
    }

    private String childText(Element parent, String tag, String def) {
        Element el = firstChild(parent, tag);
        if (el != null && el.getTextContent() != null && !el.getTextContent().trim().isEmpty()) {
            return el.getTextContent().trim();
        }
        return def;
    }

    private double parseDoubleSafe(String val, double def) {
        try {
            return Double.parseDouble(val.trim());
        } catch (Exception e) {
            return def;
        }
    }

    private String normalize(String text) {
        if (text == null) return "";
        String nfd = Normalizer.normalize(text.toLowerCase().replace("đ", "d"), Normalizer.Form.NFD);
        return nfd.replaceAll("\\p{InCombiningDiacriticalMarks}+", "").replaceAll("\\s+", " ").trim();
    }
}
