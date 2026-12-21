package eu.fordo.mailadmin.servlet;

import eu.fordo.mailadmin.service.PublicPath;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;

/** Dashboard (/my-accounts) is the landing page after login, for both ADMIN and USER. */
@WebServlet("")
public class HomeServlet extends HttpServlet {
    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        resp.sendRedirect(PublicPath.ctx(req) + "/my-accounts");
    }
}
