package cl.duoc.resumenes.repository;

import cl.duoc.resumenes.model.Evento;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EventoRepository extends JpaRepository<Evento, Long> {
}
