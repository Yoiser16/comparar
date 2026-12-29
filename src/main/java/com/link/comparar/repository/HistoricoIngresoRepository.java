package com.link.comparar.repository;

import com.link.comparar.model.HistoricoIngreso;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface HistoricoIngresoRepository extends JpaRepository<HistoricoIngreso, Long> {
    @Query("select h from HistoricoIngreso h where upper(trim(h.sheet))=?1 and (?2='all' or h.periodoComparacion=?2)")
    org.springframework.data.domain.Page<HistoricoIngreso> paginaPlataforma(String sheet,String periodo,
            org.springframework.data.domain.Pageable pageable);

    @Query("select h from HistoricoIngreso h where upper(trim(h.sheet))=?1 and (?2='all' or h.periodoComparacion=?2) and h.id not in ?3")
    org.springframework.data.domain.Page<HistoricoIngreso> paginaLiquidable(String sheet,String periodo,
            java.util.Set<Long> excluded,org.springframework.data.domain.Pageable pageable);

    /**
     * Busca registros por identificación
     */
    List<HistoricoIngreso> findByIdentificacion(String identificacion);

    /**
     * Busca todos los registros ordenados por fecha más reciente primero
     */
    @Query("select h from HistoricoIngreso h order by h.fechaRegistro desc, h.id asc")
    List<HistoricoIngreso> findAllByOrderByFechaRegistroDesc();

    /**
     * Busca registros dentro de un rango de fechas
     */
    List<HistoricoIngreso> findByFechaRegistroBetween(LocalDateTime inicio, LocalDateTime fin);

    /**
     * Busca por nombre completo (ignorando mayúsculas/minúsculas)
     */
    List<HistoricoIngreso> findByNombreCompletoContainingIgnoreCase(String nombre);

    /**
     * Busca registros por periodo de comparación
     */
    List<HistoricoIngreso> findByPeriodoComparacionOrderByFechaRegistroDesc(String periodoComparacion);

    /**
     * Busca registros por plataforma/sheet
     */
    List<HistoricoIngreso> findBySheetIgnoreCaseOrderByFechaRegistroDesc(String sheet);

    /**
     * Busca registros por plataforma/sheet y periodo
     */
    List<HistoricoIngreso> findBySheetIgnoreCaseAndPeriodoComparacionOrderByFechaRegistroDesc(String sheet, String periodoComparacion);

    /**
     * Obtiene todos los periodos únicos disponibles
     */
    @Query("""
            SELECT h.periodoComparacion FROM HistoricoIngreso h
            WHERE h.periodoComparacion IS NOT NULL
            GROUP BY h.periodoComparacion
            ORDER BY LOWER(h.periodoComparacion) DESC, h.periodoComparacion DESC
            """)
    List<String> findDistinctPeriodos();

    /**
     * Obtiene los periodos únicos disponibles para una plataforma/sheet específica
     */
    @Query("""
            SELECT h.periodoComparacion FROM HistoricoIngreso h
            WHERE UPPER(h.sheet) = UPPER(?1) AND h.periodoComparacion IS NOT NULL
            GROUP BY h.periodoComparacion
            ORDER BY LOWER(h.periodoComparacion) DESC, h.periodoComparacion DESC
            """)
    List<String> findDistinctPeriodosBySheet(String sheet);

    /**
     * Verifica si ya existe un registro para una identificación en un periodo
     * específico
     * (evitar duplicados exactos en el mismo periodo)
     */
    @Query("SELECT COUNT(h) > 0 FROM HistoricoIngreso h WHERE h.identificacion = ?1 AND h.periodoComparacion = ?2")
    boolean existsByIdentificacionAndPeriodoComparacion(String identificacion, String periodoComparacion);

    /**
     * Elimina todos los registros de un periodo específico
     */
    void deleteByPeriodoComparacion(String periodoComparacion);
}
