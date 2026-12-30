//package com.shopsphere.auth;
//
//import com.shopsphere.user.User;
//import java.io.UnsupportedEncodingException;
//import jakarta.mail.MessagingException;
//import jakarta.mail.internet.MimeMessage;
//import org.springframework.beans.factory.annotation.Autowired;
//import org.springframework.beans.factory.annotation.Value;
//import org.springframework.mail.javamail.JavaMailSender;
//import org.springframework.mail.javamail.MimeMessageHelper;
//import org.springframework.stereotype.Service;
//
//@Service
//public class EmailService
//{
//    @Autowired(required = false)
//    private JavaMailSender sender;
//
//    @Value("${app.mail.enabled:false}")
//    private boolean enabled;
//
//    @Value("${app.mail.from:}")
//    private String from;
//
//    @Value("${app.mail.from-name:ShopSphere}")
//    private String fromName;
//
//    public boolean sendVerification(User user, String link)
//    {
//        return send(
//                user,
//                "Verify your ShopSphere account",
//                "Verify your email",
//                link,
//                "Welcome to ShopSphere. Confirm your email to start shopping our curated collection.",
//                "Verify email"
//        );
//    }
//
//    public boolean sendReset(User user, String link)
//    {
//        return send(
//                user,
//                "Reset your ShopSphere password",
//                "Reset your password",
//                link,
//                "We received a request to reset your ShopSphere password. This link expires soon.",
//                "Reset password"
//        );
//    }
//
//    public boolean sendNotification(
//            String recipient,
//            String subject,
//            String heading,
//            String copy,
//            String details)
//    {
//        if (!enabled || sender == null)
//        {
//            return false;
//        }
//
//        try
//        {
//            MimeMessage message = sender.createMimeMessage();
//            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
//            helper.setTo(recipient);
//            setFrom(helper);
//            helper.setSubject(subject);
//            helper.setText(notificationTemplate(heading, copy, details), true);
//            sender.send(message);
//            return true;
//        }
//        catch (MessagingException | UnsupportedEncodingException | RuntimeException exception)
//        {
//            System.err.println("Mail delivery failed: " + exception.getClass().getSimpleName());
//            return false;
//        }
//    }
//
//    private boolean send(
//            User user,
//            String subject,
//            String heading,
//            String link,
//            String copy,
//            String button)
//    {
//        if (!enabled || sender == null)
//        {
//            return false;
//        }
//
//        try
//        {
//            MimeMessage message = sender.createMimeMessage();
//            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
//            helper.setTo(user.getEmail());
//
//            setFrom(helper);
//
//            helper.setSubject(subject);
//            helper.setText(template(heading, copy, link, button), true);
//            sender.send(message);
//            return true;
//        }
//        catch (MessagingException | UnsupportedEncodingException | RuntimeException exception)
//        {
//            System.err.println("Mail delivery failed: " + exception.getClass().getSimpleName());
//            return false;
//        }
//    }
//
//    private String template(
//            String heading,
//            String copy,
//            String link,
//            String button)
//    {
//        return """
//                <!doctype html>
//                <html>
//                    <body style="margin:0;background:#f5f4ef;color:#20241f;font-family:Arial,sans-serif">
//                        <div style="max-width:620px;margin:32px auto;padding:0 18px">
//                            <div style="background:#20241f;color:#f5f4ef;padding:18px 24px;border-radius:12px 12px 0 0;font-size:20px;font-weight:700">
//                                ShopSphere
//                            </div>
//                            <div style="background:#fffefa;border:1px solid #deded6;padding:36px 28px;border-radius:0 0 12px 12px">
//                                <p style="margin:0 0 12px;color:#c45b3b;font-size:11px;letter-spacing:2px;font-weight:700">
//                                    SHOPSPHERE ACCOUNT
//                                </p>
//                                <h1 style="margin:0 0 16px;font-size:28px;color:#20241f">
//                                    %s
//                                </h1>
//                                <p style="font-size:16px;line-height:1.6;color:#6e756d">
//                                    %s
//                                </p>
//                                <p style="margin:28px 0">
//                                    <a href="%s" style="display:inline-block;background:#c45b3b;color:#ffffff;text-decoration:none;padding:13px 20px;border-radius:8px;font-weight:700">
//                                        %s
//                                    </a>
//                                </p>
//                            </div>
//                            <p style="text-align:center;color:#6e756d;font-size:12px;padding:16px">
//                                ShopSphere
//                            </p>
//                        </div>
//                    </body>
//                </html>
//                """.formatted(heading, copy, link, button);
//    }
//
//    private void setFrom(MimeMessageHelper helper) throws MessagingException, UnsupportedEncodingException
//    {
//        if (from != null && !from.isBlank())
//        {
//            String displayName = fromName == null || fromName.isBlank() ? "ShopSphere" : fromName.trim();
//            helper.setFrom(from, displayName);
//        }
//    }
//
//    private String notificationTemplate(String heading, String copy, String details)
//    {
//        String detailHtml = details == null || details.isBlank()
//                ? ""
//                : "<div style=\"margin-top:24px;padding:16px;background:#f5f4ef;border-radius:8px;line-height:1.7\">"
//                        + escape(details).replace("\n", "<br>")
//                        + "</div>";
//
//        return """
//                <!doctype html>
//                <html>
//                    <body style="margin:0;background:#f5f4ef;color:#20241f;font-family:Arial,sans-serif">
//                        <div style="max-width:620px;margin:32px auto;padding:0 18px">
//                            <div style="background:#20241f;color:#f5f4ef;padding:18px 24px;border-radius:12px 12px 0 0;font-size:20px;font-weight:700">
//                                ShopSphere
//                            </div>
//                            <div style="background:#fffefa;border:1px solid #deded6;padding:36px 28px;border-radius:0 0 12px 12px">
//                                <p style="margin:0 0 12px;color:#c45b3b;font-size:11px;letter-spacing:2px;font-weight:700">
//                                    ORDER UPDATE
//                                </p>
//                                <h1 style="margin:0 0 16px;font-size:28px;color:#20241f">%s</h1>
//                                <p style="font-size:16px;line-height:1.6;color:#6e756d">%s</p>
//                                %s
//                            </div>
//                            <p style="text-align:center;color:#6e756d;font-size:12px;padding:16px">ShopSphere</p>
//                        </div>
//                    </body>
//                </html>
//                """.formatted(escape(heading), escape(copy), detailHtml);
//    }
//
//    private String escape(String value)
//    {
//        return value.replace("&", "&amp;")
//                .replace("<", "&lt;")
//                .replace(">", "&gt;")
//                .replace("\"", "&quot;")
//                .replace("'", "&#39;");
//    }
//}


package com.shopsphere.auth;

import com.shopsphere.user.User;
import java.io.UnsupportedEncodingException;
import java.util.List;
import java.util.Map;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Service
public class EmailService {

    @Autowired(required = false)
    private JavaMailSender sender;

    @Value("${app.mail.enabled:false}")
    private boolean enabled;

    @Value("${app.mail.provider:smtp}")
    private String provider;

    @Value("${app.mail.brevo-api-key:}")
    private String brevoApiKey;

    @Value("${app.mail.from:}")
    private String from;

    @Value("${app.mail.from-name:ShopSphere}")
    private String fromName;

    private final RestClient brevoClient = RestClient.builder()
            .baseUrl("https://api.brevo.com/v3")
            .build();

    public boolean sendVerification(User user, String link) {
        return send(user.getEmail(),
                "Verify your ShopSphere account",
                template("Verify your email",
                        "Welcome to ShopSphere. Confirm your email to start shopping our curated collection.",
                        link, "Verify email"));
    }

    public boolean sendReset(User user, String link) {
        return send(user.getEmail(),
                "Reset your ShopSphere password",
                template("Reset your password",
                        "We received a request to reset your ShopSphere password. This link expires soon.",
                        link, "Reset password"));
    }

    public boolean sendNotification(String recipient, String subject,
                                    String heading, String copy, String details) {
        return send(recipient, subject, notificationTemplate(heading, copy, details));
    }

    private boolean send(String recipient, String subject, String html) {
        if (!enabled) {
            System.err.println("Email delivery is disabled (MAIL_ENABLED=false).");
            return false;
        }
        if (recipient == null || recipient.isBlank() || from == null || from.isBlank()) {
            System.err.println("Email recipient or verified sender address is missing.");
            return false;
        }

        if ("brevo-api".equalsIgnoreCase(provider.trim())) {
            return sendWithBrevo(recipient.trim(), subject, html);
        }
        return sendWithSmtp(recipient.trim(), subject, html);
    }

    private boolean sendWithBrevo(String recipient, String subject, String html) {
        if (brevoApiKey == null || brevoApiKey.isBlank()) {
            System.err.println("Brevo delivery selected but BREVO_API_KEY is missing.");
            return false;
        }

        try {
            Map<String, Object> payload = Map.of(
                    "sender", Map.of("name", safeFromName(), "email", from.trim()),
                    "to", List.of(Map.of("email", recipient)),
                    "subject", subject,
                    "htmlContent", html);

            brevoClient.post()
                    .uri("/smtp/email")
                    .header("api-key", brevoApiKey.trim())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .toBodilessEntity();

            return true;
        } catch (RestClientException exception) {
            // Avoid logging API keys, email contents, tokens, or provider response bodies.
            System.err.println("Brevo delivery failed: " + exception.getClass().getSimpleName());
            return false;
        }
    }

    private boolean sendWithSmtp(String recipient, String subject, String html) {
        if (sender == null) {
            System.err.println("SMTP delivery selected but JavaMailSender is unavailable.");
            return false;
        }
        try {
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setTo(recipient);
            helper.setFrom(from.trim(), safeFromName());
            helper.setSubject(subject);
            helper.setText(html, true);
            sender.send(message);
            return true;
        } catch (MessagingException | UnsupportedEncodingException | RuntimeException exception) {
            System.err.println("SMTP delivery failed: " + exception.getClass().getSimpleName());
            return false;
        }
    }

    private String template(String heading, String copy, String link, String button) {
        return """
                <!doctype html>
                <html><body style="margin:0;background:#f5f4ef;color:#20241f;font-family:Arial,sans-serif">
                  <div style="max-width:620px;margin:32px auto;padding:0 18px">
                    <div style="background:#20241f;color:#f5f4ef;padding:18px 24px;border-radius:12px 12px 0 0;font-size:20px;font-weight:700">ShopSphere</div>
                    <div style="background:#fffefa;border:1px solid #deded6;padding:36px 28px;border-radius:0 0 12px 12px">
                      <p style="margin:0 0 12px;color:#c45b3b;font-size:11px;letter-spacing:2px;font-weight:700">SHOPSPHERE ACCOUNT</p>
                      <h1 style="margin:0 0 16px;font-size:28px;color:#20241f">%s</h1>
                      <p style="font-size:16px;line-height:1.6;color:#6e756d">%s</p>
                      <p style="margin:28px 0"><a href="%s" style="display:inline-block;background:#c45b3b;color:#fff;text-decoration:none;padding:13px 20px;border-radius:8px;font-weight:700">%s</a></p>
                    </div>
                    <p style="text-align:center;color:#6e756d;font-size:12px;padding:16px">ShopSphere</p>
                  </div>
                </body></html>
                """.formatted(escape(heading), escape(copy), escape(link), escape(button));
    }

    private String notificationTemplate(String heading, String copy, String details) {
        String detailHtml = details == null || details.isBlank() ? "" :
                "<div style=\"margin-top:24px;padding:16px;background:#f5f4ef;border-radius:8px;line-height:1.7\">" +
                        escape(details).replace("\n", "<br>") + "</div>";
        return """
                <!doctype html><html><body style="margin:0;background:#f5f4ef;color:#20241f;font-family:Arial,sans-serif">
                  <div style="max-width:620px;margin:32px auto;padding:0 18px">
                    <div style="background:#20241f;color:#f5f4ef;padding:18px 24px;border-radius:12px 12px 0 0;font-size:20px;font-weight:700">ShopSphere</div>
                    <div style="background:#fffefa;border:1px solid #deded6;padding:36px 28px;border-radius:0 0 12px 12px">
                      <p style="margin:0 0 12px;color:#c45b3b;font-size:11px;letter-spacing:2px;font-weight:700">ORDER UPDATE</p>
                      <h1 style="margin:0 0 16px;font-size:28px;color:#20241f">%s</h1>
                      <p style="font-size:16px;line-height:1.6;color:#6e756d">%s</p>%s
                    </div><p style="text-align:center;color:#6e756d;font-size:12px;padding:16px">ShopSphere</p>
                  </div>
                </body></html>
                """.formatted(escape(heading), escape(copy), detailHtml);
    }

    private String safeFromName() {
        return fromName == null || fromName.isBlank() ? "ShopSphere" : fromName.trim();
    }

    private String escape(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
