package com.twinchainstudios.ourkanban.service.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

@Service
public class EmailService {

    private final JavaMailSender mailSender;

    @Value("${app.frontend-url}")
    private String frontendUrl;

    public EmailService(JavaMailSender mailSender) {
        this.mailSender = mailSender;
    }
    @Async
    public void sendVerificationEmail(String to, String token) {
        String link = frontendUrl + "/verify-email?token=" + token;

        SimpleMailMessage message = new SimpleMailMessage();
        message.setTo(to);
        message.setSubject("[OurKanban] Verify your OurKanban email");
        message.setText(
                "Welcome to OurKanban!\n\n" +
                "Please verify your email by clicking the link below:\n\n" +
                link + "\n\n" +
                "This link expires in 24 hours."
        );
        
        mailSender.send(message);
    }
    @Async
    public void sendJoinRequestEmail(String to, String workGroupName, String invitorUsername) {
        String link = frontendUrl + "/home";
        SimpleMailMessage message = new SimpleMailMessage();
        message.setTo(to);
        message.setSubject("[OurKanban] Join Request for " + workGroupName);
        message.setText(
                "Hello " + to + ",\n\n" +
                invitorUsername + " has invited you to join the work group '" + workGroupName + "'.\n\n" +
                "Please review the join request by clicking the link below (home page of OurKanban):\n\n" +
                link + "\n\n" +
                "Thank you!"
        );

        mailSender.send(message);
    }

    /** Plain notification email (announcements and other API-triggered messages). */
    @Async
    public void sendPlain(String to, String subject, String text) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setTo(to);
        message.setSubject("[OurKanban] " + subject);
        message.setText(text);
        mailSender.send(message);
    }
}
