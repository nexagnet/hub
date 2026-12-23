package vn.nexagnet.hub.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Từ chối biểu mẫu gửi từ trang khác, và đặt tiêu đề an toàn cho mọi phản hồi: không script, không khung nhúng, trình duyệt không lưu trang có tin khách. */
@Component
public class SecurityHeaders extends OncePerRequestFilter {

    static final String CSP = "default-src 'none'; style-src 'self'; form-action 'self'; base-uri 'none'; frame-ancestors 'none'";

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        // same-origin chứ không no-referrer: với no-referrer trình duyệt gửi "Origin: null" cho chính biểu mẫu của hub, không kiểm được.
        res.setHeader("Content-Security-Policy", CSP);
        res.setHeader("X-Content-Type-Options", "nosniff");
        res.setHeader("Referrer-Policy", "same-origin");
        res.setHeader("X-Robots-Tag", "noindex");
        res.setHeader("Cache-Control", "no-store");
        if (fromOtherSite(req)) {
            res.setStatus(HttpServletResponse.SC_FORBIDDEN);
            return;
        }
        chain.doFilter(req, res);
    }

    /** SameSite tính theo tên miền đăng ký nên không chặn được trang ở tên miền phụ khác; biểu mẫu phải đến từ đúng địa chỉ đang mở. */
    private static boolean fromOtherSite(HttpServletRequest req) {
        String origin = req.getHeader("Origin");
        return "POST".equals(req.getMethod()) && origin != null && !origin.equalsIgnoreCase(AdhLogin.origin(req));
    }
}
