package shortener;

import shortener.core.Link;
import shortener.core.LinkException;
import shortener.core.LinkService;
import shortener.infra.AppConfig;
import shortener.infra.DesktopBrowser;
import shortener.infra.FileLinkRepository;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Scanner;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Interactive console entry point. */
public final class Main {
    private Main() { }

    public static void main(String[] args) {
        try {
            AppConfig config = AppConfig.load(Path.of(args.length == 0 ? "config.properties" : args[0]));
            LinkService service = new LinkService(new FileLinkRepository(config.dataFile()),
                    new DesktopBrowser(), Clock.systemUTC(), config.ttl(), config.defaultLimit());
            run(service, config);
        } catch (IOException | IllegalArgumentException | IllegalStateException e) {
            System.err.println("Ошибка запуска: " + e.getMessage());
        }
    }

    private static void run(LinkService service, AppConfig config) {
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "expiry-cleanup");
            thread.setDaemon(true);
            return thread;
        });
        Runnable cleanup = () -> {
            try {
                for (Link link : service.cleanup()) {
                    System.out.println("Срок ссылки " + link.code() + " истёк (владелец " + link.owner() + "). Создайте новую ссылку.");
                }
            } catch (RuntimeException e) {
                System.err.println("Ошибка очистки: " + e.getMessage());
            }
        };
        cleanup.run();
        long interval = config.cleanupInterval().toSeconds();
        scheduler.scheduleWithFixedDelay(cleanup, interval, interval, TimeUnit.SECONDS);
        UUID owner = null;
        System.out.println("Сервис коротких ссылок. Введите help для списка команд.");
        try (Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8)) {
            while (true) {
                System.out.print("> ");
                if (!scanner.hasNextLine()) break;
                String line = scanner.nextLine().trim();
                if (line.isEmpty()) continue;
                String[] parts = line.split("\\s+");
                try {
                    switch (parts[0].toLowerCase(java.util.Locale.ROOT)) {
                        case "help" -> help();
                        case "exit" -> { return; }
                        case "user" -> {
                            requireArgs(parts, 2, "user UUID");
                            if (parts[1].equalsIgnoreCase("new")) {
                                owner = null;
                                System.out.println("Новый пользователь: UUID появится после создания первой ссылки.");
                            } else {
                                owner = UUID.fromString(parts[1]);
                                System.out.println("Текущий пользователь: " + owner);
                            }
                        }
                        case "whoami" -> System.out.println(owner == null ? "Пользователь ещё не выбран." : owner);
                        case "create" -> {
                            if (parts.length < 2 || parts.length > 3) throw new IllegalArgumentException("Формат: create URL [лимит]");
                            int limit = parts.length == 3 ? Integer.parseInt(parts[2]) : service.defaultLimit();
                            UUID candidate = owner == null ? UUID.randomUUID() : owner;
                            Link link = service.create(candidate, parts[1], limit);
                            if (owner == null) {
                                owner = candidate;
                                System.out.println("Ваш UUID: " + owner + ". Сохраните его для управления ссылками.");
                            }
                            System.out.println("Короткая ссылка: " + link.code() + "; действует до " + link.expiresAt());
                        }
                        case "open" -> {
                            requireArgs(parts, 2, "open КОД");
                            Link link = service.open(parts[1]);
                            System.out.println("Открыто. Переходов: " + link.visits() + "/" + link.limit());
                            if (link.visits() == link.limit()) System.out.println("Лимит исчерпан. Создайте новую ссылку.");
                        }
                        case "list" -> {
                            requireArgs(parts, 1, "list");
                            if (owner == null) throw new IllegalArgumentException("Сначала выберите пользователя командой user UUID.");
                            for (Link link : service.list(owner)) System.out.println(link.code() + " -> " + link.url() + " | " + link.visits() + "/" + link.limit() + " | до " + link.expiresAt());
                        }
                        case "limit" -> {
                            requireArgs(parts, 3, "limit КОД ЧИСЛО");
                            if (owner == null) throw new IllegalArgumentException("Сначала выберите пользователя командой user UUID.");
                            service.editLimit(owner, parts[1], Integer.parseInt(parts[2]));
                            System.out.println("Лимит изменён.");
                        }
                        case "delete" -> {
                            requireArgs(parts, 2, "delete КОД");
                            if (owner == null) throw new IllegalArgumentException("Сначала выберите пользователя командой user UUID.");
                            service.delete(owner, parts[1]);
                            System.out.println("Ссылка удалена.");
                        }
                        default -> System.out.println("Неизвестная команда. Введите help.");
                    }
                } catch (LinkException | IllegalArgumentException | IOException e) {
                    System.out.println("Ошибка: " + e.getMessage());
                } catch (java.io.UncheckedIOException e) {
                    System.out.println("Ошибка хранения: " + e.getMessage());
                }
            }
        } finally {
            scheduler.shutdownNow();
        }
    }

    private static void requireArgs(String[] parts, int count, String usage) {
        if (parts.length != count) throw new IllegalArgumentException("Формат: " + usage);
    }

    private static void help() {
        System.out.println("create URL [лимит] — создать ссылку\nuser UUID — выбрать пользователя\nuser new — начать работу как новый пользователь\nwhoami — показать UUID\nlist — мои ссылки\nopen КОД — открыть ссылку\nlimit КОД ЧИСЛО — изменить лимит\ndelete КОД — удалить ссылку\nhelp — помощь\nexit — выход");
    }
}
