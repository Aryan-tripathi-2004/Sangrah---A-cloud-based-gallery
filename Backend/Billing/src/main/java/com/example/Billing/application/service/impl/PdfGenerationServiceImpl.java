package com.example.Billing.application.service.impl;

import com.example.Billing.application.service.interfaces.IPDFGenerationService;
import com.example.Billing.infrastructure.persistence.document.InvoiceDocument;
import com.example.Billing.infrastructure.persistence.repository.InvoiceRepository;
import com.example.Billing.shared.exception.BillingProcessingException;
import com.example.Billing.shared.exception.ResourceNotFoundException;
import com.example.Billing.shared.util.BillingCalculator;
import com.itextpdf.kernel.font.PdfFont;
import com.itextpdf.kernel.font.PdfFontFactory;
import com.itextpdf.kernel.pdf.PdfDocument;
import com.itextpdf.kernel.pdf.PdfWriter;
import com.itextpdf.layout.Document;
import com.itextpdf.layout.element.Cell;
import com.itextpdf.layout.element.Paragraph;
import com.itextpdf.layout.element.Table;
import com.itextpdf.layout.properties.TextAlignment;
import com.itextpdf.layout.properties.UnitValue;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

@Service
@RequiredArgsConstructor
@Slf4j
public class PdfGenerationServiceImpl implements IPDFGenerationService {

    private final InvoiceRepository invoiceRepository;
    private final BillingCalculator billingCalculator;
    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("dd-MMM-yyyy");

    @Override
    public byte[] generateInvoicePDF(String invoiceId) {
        try {
            log.info("Starting PDF generation for invoice: {}", invoiceId);
            InvoiceDocument invoice = invoiceRepository.findByInvoiceId(invoiceId)
                    .orElseThrow(() -> new ResourceNotFoundException("Invoice not found: " + invoiceId));

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            PdfWriter pdfWriter = new PdfWriter(baos);
            PdfDocument pdfDocument = new PdfDocument(pdfWriter);
            Document document = new Document(pdfDocument);

            PdfFont font = PdfFontFactory.createFont("Helvetica");
            PdfFont boldFont = PdfFontFactory.createFont("Helvetica-Bold");

            addInvoiceHeader(document, boldFont, font);
            addInvoiceDetails(document, invoice, boldFont, font);
            addChargesTable(document, invoice, boldFont, font);
            addInvoiceFooter(document, invoice, font);

            document.close();
            byte[] pdfContent = baos.toByteArray();
            log.info("PDF generated successfully: {} bytes", pdfContent.length);
            return pdfContent;
        } catch (ResourceNotFoundException e) {
            throw e;
        } catch (Exception e) {
            log.error("PDF generation failed for invoice {}: {}", invoiceId, e.getMessage(), e);
            throw new BillingProcessingException(
                    "Unable to generate PDF invoice at this time due to an internal rendering error.");
        }
    }

    private void addInvoiceHeader(Document doc, PdfFont boldFont, PdfFont font) {
        doc.add(new Paragraph("SANGRAH")
                .setFont(boldFont)
                .setFontSize(28)
                .setTextAlignment(TextAlignment.CENTER));
        doc.add(new Paragraph("Cloud Storage Platform")
                .setFont(font)
                .setFontSize(10)
                .setTextAlignment(TextAlignment.CENTER));
        doc.add(new Paragraph(""));
        doc.add(new Paragraph("INVOICE")
                .setFont(boldFont)
                .setFontSize(18)
                .setTextAlignment(TextAlignment.CENTER));
        doc.add(new Paragraph(""));
    }

    private void addInvoiceDetails(Document doc, InvoiceDocument invoice, PdfFont boldFont, PdfFont font) {
        Table detailsTable = new Table(new float[]{1, 1});
        detailsTable.setWidth(UnitValue.createPercentValue(100));

        Cell leftCell = new Cell();
        leftCell.add(new Paragraph("Invoice Number:").setFont(boldFont));
        leftCell.add(new Paragraph(safeText(invoice.getInvoiceId())).setFont(font));
        leftCell.add(new Paragraph("Issue Date:").setFont(boldFont));
        leftCell.add(new Paragraph(formatInstant(invoice.getIssuedDate())).setFont(font));
        leftCell.add(new Paragraph("Due Date:").setFont(boldFont));
        leftCell.add(new Paragraph(formatInstant(invoice.getDueDate())).setFont(font));
        detailsTable.addCell(leftCell);

        Cell rightCell = new Cell();
        rightCell.add(new Paragraph("Bill To:").setFont(boldFont));
        rightCell.add(new Paragraph("User ID: " + safeText(invoice.getUserId())).setFont(font));
        rightCell.add(new Paragraph("Email: " + (invoice.getUserEmail() != null ? invoice.getUserEmail() : "N/A")).setFont(font));
        rightCell.add(new Paragraph("Billing Period:").setFont(boldFont));
        String period = invoice.getBillingPeriod() != null
                ? formatInstant(invoice.getBillingPeriod().getStartDate()) + " to " + formatInstant(invoice.getBillingPeriod().getEndDate())
                : "N/A";
        rightCell.add(new Paragraph(period).setFont(font));
        detailsTable.addCell(rightCell);

        doc.add(detailsTable);
        doc.add(new Paragraph(""));
    }

    private void addChargesTable(Document doc, InvoiceDocument invoice, PdfFont boldFont, PdfFont font) {
        InvoiceDocument.StorageMetrics metrics = invoice.getStorageMetrics() != null
                ? invoice.getStorageMetrics()
                : InvoiceDocument.StorageMetrics.builder()
                    .imageGBDays(BigDecimal.ZERO).imageCost(BigDecimal.ZERO)
                    .videoGBDays(BigDecimal.ZERO).videoCost(BigDecimal.ZERO)
                    .totalGBDays(BigDecimal.ZERO).build();
        InvoiceDocument.Charges charges = invoice.getCharges() != null
                ? invoice.getCharges()
                : InvoiceDocument.Charges.builder()
                    .storageRate(billingCalculator.getStorageRatePerGbDay())
                    .subtotal(BigDecimal.ZERO).taxRate(BigDecimal.ZERO)
                    .tax(BigDecimal.ZERO).totalAmount(BigDecimal.ZERO).build();

        Table storageTable = new Table(new float[]{2, 1, 1, 1});
        storageTable.setWidth(UnitValue.createPercentValue(100));

        storageTable.addHeaderCell(new Cell().add(new Paragraph("Storage Type").setFont(boldFont)));
        storageTable.addHeaderCell(new Cell().add(new Paragraph("Usage (GB-Days)").setFont(boldFont)));
        storageTable.addHeaderCell(new Cell().add(new Paragraph("Rate/GB-Day").setFont(boldFont)));
        storageTable.addHeaderCell(new Cell().add(new Paragraph("Amount").setFont(boldFont)));

        storageTable.addCell(new Paragraph("Gallery & Event Images").setFont(font));
        storageTable.addCell(new Paragraph(String.format("%.2f", safeBd(metrics.getImageGBDays()))).setFont(font));
        storageTable.addCell(new Paragraph(billingCalculator.formatRateForPdf(safeBd(charges.getStorageRate()))).setFont(font));
        storageTable.addCell(new Paragraph(billingCalculator.formatCurrencyForPdf(safeBd(metrics.getImageCost()))).setFont(font));

        storageTable.addCell(new Paragraph("Gallery & Event Videos").setFont(font));
        storageTable.addCell(new Paragraph(String.format("%.2f", safeBd(metrics.getVideoGBDays()))).setFont(font));
        storageTable.addCell(new Paragraph(billingCalculator.formatRateForPdf(safeBd(charges.getStorageRate()))).setFont(font));
        storageTable.addCell(new Paragraph(billingCalculator.formatCurrencyForPdf(safeBd(metrics.getVideoCost()))).setFont(font));

        storageTable.addCell(new Paragraph("Total Storage Usage").setFont(boldFont));
        storageTable.addCell(new Paragraph(String.format("%.2f", safeBd(metrics.getTotalGBDays()))).setFont(boldFont));
        storageTable.addCell(new Paragraph(""));
        storageTable.addCell(new Paragraph(""));

        doc.add(storageTable);
        doc.add(new Paragraph(""));

        Table summaryTable = new Table(new float[]{1, 1});
        summaryTable.setWidth(UnitValue.createPercentValue(100));
        summaryTable.addCell(new Cell().add(new Paragraph("Subtotal:").setFont(boldFont)));
        summaryTable.addCell(new Cell().add(new Paragraph(billingCalculator.formatCurrencyForPdf(safeBd(charges.getSubtotal()))).setFont(font)));

        BigDecimal taxPct = safeBd(charges.getTaxRate()).multiply(BigDecimal.valueOf(100));
        summaryTable.addCell(new Cell().add(new Paragraph("Tax (" + String.format("%.0f%%", taxPct) + "):").setFont(boldFont)));
        summaryTable.addCell(new Cell().add(new Paragraph(billingCalculator.formatCurrencyForPdf(safeBd(charges.getTax()))).setFont(font)));

        summaryTable.addCell(new Cell().add(new Paragraph("Total Amount:").setFont(boldFont)));
        summaryTable.addCell(new Cell().add(new Paragraph(billingCalculator.formatCurrencyForPdf(safeBd(charges.getTotalAmount()))).setFont(boldFont)));
        doc.add(summaryTable);
    }

    private void addInvoiceFooter(Document doc, InvoiceDocument invoice, PdfFont font) {
        doc.add(new Paragraph(""));
        doc.add(new Paragraph(""));

        String statusText;
        if (invoice.getStatus() != null && "PAID".equals(invoice.getStatus().name())) {
            statusText = invoice.getPaidDate() != null
                    ? "PAID on " + formatInstant(invoice.getPaidDate())
                    : "PAID";
        } else {
            statusText = invoice.getStatus() != null ? invoice.getStatus().name() : "PENDING";
        }

        doc.add(new Paragraph("Status: " + statusText).setFont(font).setFontSize(10));
        doc.add(new Paragraph("Thank you for using Sangrah Cloud Storage!")
                .setFont(font)
                .setFontSize(8)
                .setTextAlignment(TextAlignment.CENTER));
        doc.add(new Paragraph("For support, visit www.sangrah.com or email support@sangrah.com")
                .setFont(font)
                .setFontSize(7)
                .setTextAlignment(TextAlignment.CENTER));
    }

    private String formatInstant(Instant instant) {
        return instant != null ? instant.atZone(ZoneOffset.UTC).toLocalDate().format(DATE_FORMATTER) : "N/A";
    }

    private String safeText(String val) {
        return val != null ? val : "N/A";
    }

    private BigDecimal safeBd(BigDecimal val) {
        return val != null ? val : BigDecimal.ZERO;
    }
}
