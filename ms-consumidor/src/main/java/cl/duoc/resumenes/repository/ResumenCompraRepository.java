package cl.duoc.resumenes.repository;

import cl.duoc.resumenes.model.ResumenCompra;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ResumenCompraRepository extends JpaRepository<ResumenCompra, Long> {

    Optional<ResumenCompra> findByCodigoBoleta(String codigoBoleta);
}
