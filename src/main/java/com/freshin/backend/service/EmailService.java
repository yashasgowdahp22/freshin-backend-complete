package com.freshin.backend.service;

import java.util.concurrent.CompletableFuture;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import com.freshin.backend.entity.PortalType;

/**
 * Dispatches outbound transactional emails such as portal-scoped password reset instructions.
 */
@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);

    private final ObjectProvider<JavaMailSender> mailSenderProvider;
    private final boolean mailEnabled;
    private final String fromAddress;

    public EmailService(
            ObjectProvider<JavaMailSender> mailSenderProvider,
            @Value("${app.mail.enabled:false}") boolean mailEnabled,
            @Value("${app.mail.from:no-reply@fresh.in}") String fromAddress) {
        this.mailSenderProvider = mailSenderProvider;
        this.mailEnabled = mailEnabled;
        this.fromAddress = fromAddress;
    }

    public boolean isMailEnabled() {
        return mailEnabled;
    }

    @Async("mailTaskExecutor")
    public CompletableFuture<Void> sendPasswordResetEmail(
            String recipientEmail,
            String recipientName,
            PortalType portalType,
            String resetLink,
            int expiryMinutes) {
        try {
            dispatchPasswordResetEmail(recipientEmail, recipientName, portalType, resetLink, expiryMinutes);
            return CompletableFuture.completedFuture(null);
        } catch (RuntimeException ex) {
            return CompletableFuture.failedFuture(ex);
        }
    }

    private void dispatchPasswordResetEmail(
            String recipientEmail,
            String recipientName,
            PortalType portalType,
            String resetLink,
            int expiryMinutes) {
        if (!mailEnabled) {
            log.info("Email delivery disabled (app.mail.enabled=false); skipping reset email for portal={}",
                    portalType);
            return;
        }

        JavaMailSender mailSender = mailSenderProvider.getIfAvailable();
        if (mailSender == null) {
            throw new MailSendException("SMTP JavaMailSender bean is not configured.");
        }

        String safeName = (recipientName != null && !recipientName.isBlank()) ? recipientName.trim() : "Customer";

        SimpleMailMessage message = new SimpleMailMessage();
        if (fromAddress != null && !fromAddress.isBlank()) {
            message.setFrom(fromAddress.trim());
        }
        message.setTo(recipientEmail);
        message.setSubject(portalType.displayLabel() + " - Password Reset Request");
        message.setText(buildResetEmailBody(safeName, portalType, resetLink, expiryMinutes));

        mailSender.send(message);
    }

    private String buildResetEmailBody(
            String recipientName,
            PortalType portalType,
            String resetLink,
            int expiryMinutes) {
        return "Hello " + recipientName + ",\n\n"
                + "We received a request to reset your password for the " + portalType.displayLabel() + ".\n\n"
                + "Use the link below to set a new password (valid for " + expiryMinutes + " minutes):\n"
                + resetLink + "\n\n"
                + "For your security, this link can only be used once and resetting your password will sign out existing sessions.\n"
                + "If you did not request a password reset, you can safely ignore this email.\n\n"
                + "- Fresh.in Team";
    }
}
