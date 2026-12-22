package ru.vladlenblch.labs_work.web;

import jakarta.inject.Inject;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import ru.vladlenblch.labs_work.service.ImportFileStorage;
import ru.vladlenblch.labs_work.service.ImportHistoryService;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

@WebServlet("/imports/download")
public class ImportFileServlet extends HttpServlet {
    @Inject private AccountBean account;
    @Inject private ImportHistoryService history;
    @Inject private ImportFileStorage storage;

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
        response.setHeader("Cache-Control", "no-store");
        long id;
        try {
            id = Long.parseLong(request.getParameter("id"));
        } catch (NumberFormatException e) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }

        try {
            var operation = history.downloadable(id, account.getUser());
            if (operation == null) {
                response.sendError(HttpServletResponse.SC_NOT_FOUND);
                return;
            }
            try (var input = storage.open(operation.getObjectKey())) {
                String name = URLEncoder.encode(operation.getFileName(), StandardCharsets.UTF_8)
                        .replace("+", "%20").replace("*", "%2A");
                response.setContentType("application/json");
                response.setHeader("X-Content-Type-Options", "nosniff");
                response.setHeader("Content-Disposition", "attachment; filename=\"import.json\"; filename*=UTF-8''" + name);
                input.transferTo(response.getOutputStream());
            }
        } catch (RuntimeException e) {
            getServletContext().log("Не удалось скачать файл импорта " + id, e);
            if (response.isCommitted()) throw e;
            response.sendError(HttpServletResponse.SC_SERVICE_UNAVAILABLE, "Не удалось скачать файл импорта");
        }
    }
}
