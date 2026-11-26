package shortener.core;

import java.util.List;
import java.util.Optional;

/** Storage operations. Implementations must preserve all link fields. */
public interface LinkRepository {
    Optional<Link> find(String code);
    List<Link> findAll();
    void save(Link link);
    void delete(String code);
}
