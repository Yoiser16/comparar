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
    interface PeriodSummary {
        String getLabel();
        java.time.LocalDateTime getRegistered();
        default java.time.LocalDate sortDay() {
            return com.link.comparar.service.PayrollPeriod.sortDay(getLabel(),getRegistered());
        }
    }

    @Query("""
            select h.periodoComparacion as label, min(h.fechaRegistro) as registered
            from HistoricoIngreso h where h.periodoComparacion is not null
            and (?1 is null or upper(h.sheet)=upper(?1))
            group by h.periodoComparacion
            order by lower(h.periodoComparacion) desc, h.periodoComparacion desc
            """)
    List<PeriodSummary> summaries(String sheet);

    default List<String> findDistinctPeriodos() {
        return findDistinctPeriodosBySheet(null);
    }

    default List<String> findDistinctPeriodosBySheet(String sheet) {
        var days = new java.util.LinkedHashMap<String,java.time.LocalDate>();
        for (var row : summaries(sheet)) days.put(row.getLabel(),row.sortDay());
        return days.keySet().stream().sorted(java.util.Comparator.comparing(days::get).reversed()).toList();
    }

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
