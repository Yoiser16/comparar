package com.link.comparar.service;

import com.link.comparar.model.FileRecord;
import com.link.comparar.model.HistoricoIngreso;
import com.link.comparar.repository.HistoricoIngresoRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class HistoricoService {

    private static final Logger logger = LoggerFactory.getLogger(HistoricoService.class);

    @Autowired
    private HistoricoIngresoRepository historicoRepository;

    private record Rates(Double discount,Double first,Double second) {
        static Rates of(HistoricoIngreso row){
            return new Rates(row.getPorcentajeDescuento(),row.getPorcentaje1(),row.getPorcentaje2());
        }
        void restore(HistoricoIngreso row){
            if(discount!=null)row.setPorcentajeDescuento(discount);
            if(first!=null)row.setPorcentaje1(first);
            if(second!=null)row.setPorcentaje2(second);
        }
    }

    /**
     * Guarda en el histórico aquellos registros que tienen ingresos
     * (Total de Monedas > 0 o cualquier campo de dinero > 0)
     */
    @Transactional
    public void guardarRegistrosConIngresos(List<FileRecord> matchingRecords, String periodoComparacion) {
        int guardados = 0;
        LocalDateTime ahora = LocalDateTime.now(java.time.ZoneId.of("America/Bogota"));

        // Si ya existen registros con este periodo, eliminarlos primero (reemplazo
        // completo)
        List<HistoricoIngreso> registrosExistentes = historicoRepository
                .findByPeriodoComparacionOrderByFechaRegistroDesc(periodoComparacion);
        // Una corrección conserva tasas, nunca importes derivados del archivo anterior.
        record Account(String sheet,String id){}
        var accounts=new java.util.HashMap<Account,Rates>();
        var bySheet=new java.util.HashMap<String,java.util.Set<Rates>>();
        for(var old:registrosExistentes){
            String platform=normalizeSheet(old.getSheet());
            Rates rate=Rates.of(old);
            accounts.putIfAbsent(new Account(platform,old.getIdentificacion()),rate);
            bySheet.computeIfAbsent(platform,k->new java.util.HashSet<>()).add(rate);
        }
        if (!registrosExistentes.isEmpty()) {
            historicoRepository.deleteByPeriodoComparacion(periodoComparacion);
            logger.info("Eliminados {} registros anteriores del periodo '{}'", registrosExistentes.size(),
                    periodoComparacion);
        }

        for (FileRecord record : matchingRecords) {
            try {
                // Extraer datos del registro
                String id = record.getId();
                Map<String, String> data = record.getData();

                // Extraer valores con mapeo de campos LIVEJOY y OLIVE
                // OLIVE: Ingresos Streamer → MONEDAS, Pago Agencia → BONO AGENCIA, Puntos
                // Canjeables → RECOMPENSA
                String nombreCompleto = obtenerNombreCompleto(data);
                Double monedas = extraerNumeroMultiple(data, "Monedas", "Ingresos", "Ingresos Streamer");
                Double totalMonedas = extraerNumero(data, "Total de Monedas");
                Double bonoAgencia = extraerNumeroMultiple(data, "Bono de Agencia $", "Bonos de streamers",
                        "Pago Agencia");
                Double recompensaEvento = extraerNumeroMultiple(data, "Recompensa de Evento $",
                        "Puntos Ganados por Usuaria", "Puntos Canjeables");
                Double bonusTop100 = extraerNumeroMultiple(data, "Bonus Top 100", "Bonus");
                Double loyaltyCredits = extraerNumero(data, "Loyalty Credits");
                Double bonusRevenue = extraerNumero(data, "Bonus Revenue");
                Integer semana = extraerEntero(data, "Semana");
                String pais = obtenerValor(data, "País");
                String whatsapp = obtenerValor(data, "WhatsApp");
                String fuente = determinarFuente(data);
                String sheet = obtenerValor(data, "Sheet");
                if (sheet != null) {
                    sheet = sheet.trim().toUpperCase();
                }
                String nombreTutora = obtenerValor(data, "NombreTutora");
                String nivel = obtenerValor(data, "Nivel");

                // Crear y guardar registro
                HistoricoIngreso historico = new HistoricoIngreso(
                        id, nombreCompleto, monedas, totalMonedas, bonoAgencia,
                        recompensaEvento, bonusTop100, loyaltyCredits, semana, pais, whatsapp, fuente,
                        sheet, periodoComparacion);
                
                // Inicializar porcentajes por defecto según la plataforma
                if (sheet != null) {
                    String normSheet = sheet.trim().toUpperCase();
                    if ("SALSA".equals(normSheet)) {
                        historico.setPorcentajeDescuento(60.0);
                    } else if ("LIVEJOY".equals(normSheet)) {
                        historico.setPorcentaje1(12.0);
                        historico.setPorcentaje2(40.0);
                    } else if ("OLIVE".equals(normSheet)) {
                        historico.setPorcentaje1(60.0);
                        historico.setPorcentaje2(40.0);
                    }
                }
                
                var previous=accounts.get(new Account(normalizeSheet(sheet),id));
                var rates=bySheet.get(normalizeSheet(sheet));
                if(previous!=null)previous.restore(historico);
                else if(rates!=null && rates.size()==1)rates.iterator().next().restore(historico);

                historico.setNombreTutora(nombreTutora);
                historico.setNivel(nivel);
                historico.setBonusRevenue(bonusRevenue);

                historicoRepository.save(historico);
                guardados++;

                logger.info("Guardado en histórico: {} - {} (Periodo: {})", id, nombreCompleto, periodoComparacion);

            } catch (Exception e) {
                throw new IllegalStateException("No se pudo guardar el período completo. Se canceló la publicación.",e);
            }
        }

        logger.info("Total de registros con ingresos guardados en histórico: {}", guardados);
    }

    /**
     * Obtiene todos los registros del histórico ordenados por fecha descendente
     */
    @Autowired private org.springframework.jdbc.core.JdbcTemplate db;

    // Keep original records and rates intact. Only the selected active publication is payable.
    private static final String HELD = """
        from p_sync s
        join p_member m on m.w=s.w and m.app=s.app and m.sid=s.sid
        join p_publication v on v.active and v.w=m.w and v.app=m.app and v.team=m.team
        left join p_choice c on c.w=s.w and c.app=s.app and c.sid=s.sid
        where (c.team is null or c.team<>m.team)
          and exists(select 1 from p_member other where other.w=m.w and other.app=m.app
                     and other.sid=m.sid and other.team<>m.team)
        """;

    private java.util.Set<Long> excludedIds(){
        return new java.util.HashSet<>(db.queryForList("""
            select h.id from historico_ingresos h join (select v.label,s.sid,s.app
            """+HELD+"""
            ) blocked on blocked.label=h.periodo_comparacion and blocked.sid=h.identificacion
                     and upper(trim(h.sheet))=blocked.app
            """,Long.class));
    }
    private List<HistoricoIngreso> liquidables(List<HistoricoIngreso> rows){
        var excluded=excludedIds();
        if(!excluded.isEmpty())rows.removeIf(r->excluded.contains(r.getId()));
        return rows;
    }
    public List<FileRecord> liquidables(String period,List<FileRecord> records){
        if(period==null)return records;
        var ids=new java.util.HashSet<>(db.queryForList("select s.sid "+HELD+" and v.label=?",String.class,period));
        return records.stream().filter(r->!ids.contains(r.getId())).toList();
    }

    public List<HistoricoIngreso> obtenerTodosLosRegistros() {
        return liquidables(historicoRepository.findAllByOrderByFechaRegistroDesc());
    }

    public org.springframework.data.domain.Page<HistoricoIngreso> paginaPlataforma(String sheet,String periodo,
            org.springframework.data.domain.Pageable pageable){
        var excluded=excludedIds();
        return excluded.isEmpty()?historicoRepository.paginaPlataforma(sheet,periodo,pageable)
            :historicoRepository.paginaLiquidable(sheet,periodo,excluded,pageable);
    }

    /**
     * Busca registros por identificación
     */
    public List<HistoricoIngreso> buscarPorIdentificacion(String identificacion) {
        return liquidables(historicoRepository.findByIdentificacion(identificacion));
    }

    /**
     * Busca registros por nombre
     */
    public List<HistoricoIngreso> buscarPorNombre(String nombre) {
        return liquidables(historicoRepository.findByNombreCompletoContainingIgnoreCase(nombre));
    }

    /**
     * Busca registros por periodo de comparación
     */
    public List<HistoricoIngreso> buscarPorPeriodo(String periodoComparacion) {
        return liquidables(historicoRepository.findByPeriodoComparacionOrderByFechaRegistroDesc(periodoComparacion));
    }

    /**
     * Busca registros por plataforma/sheet
     */
    public List<HistoricoIngreso> buscarPorSheet(String sheet) {
        return liquidables(historicoRepository.findBySheetIgnoreCaseOrderByFechaRegistroDesc(sheet));
    }

    /**
     * Busca registros por plataforma/sheet y periodo
     */
    public List<HistoricoIngreso> buscarPorSheetYPeriodo(String sheet, String periodoComparacion) {
        return liquidables(historicoRepository.findBySheetIgnoreCaseAndPeriodoComparacionOrderByFechaRegistroDesc(sheet, periodoComparacion));
    }

    /**
     * Obtiene todos los periodos únicos disponibles
     */
    public List<String> obtenerPeriodosDisponibles() {
        return historicoRepository.findDistinctPeriodos();
    }

    /**
     * Obtiene los periodos únicos disponibles para una plataforma/sheet específica
     */
    public List<String> obtenerPeriodosDisponiblesPorSheet(String sheet) {
        return historicoRepository.findDistinctPeriodosBySheet(sheet);
    }

    /**
     * Elimina todos los registros de un período específico
     */
    @Transactional
    public void eliminarPorPeriodo(String periodoComparacion) {
        historicoRepository.deleteByPeriodoComparacion(periodoComparacion);
        logger.info("Se han eliminado todos los registros del período '{}'", periodoComparacion);
    }

    /**
     * Elimina todos los registros del histórico
     */
    public long limpiarHistorico() {
        long count = historicoRepository.count();
        historicoRepository.deleteAll();
        logger.warn("Se han eliminado {} registros del histórico", count);
        return count;
    }

    /**
     * Verifica si un registro tiene ingresos
     */
    private boolean tieneIngresos(Map<String, String> data) {
        Double totalMonedas = extraerNumero(data, "Total de Monedas");
        Double bonoAgencia = extraerNumero(data, "Bono de Agencia $");
        Double recompensaEvento = extraerNumero(data, "Recompensa de Evento $");

        return (totalMonedas != null && totalMonedas > 0) ||
                (bonoAgencia != null && bonoAgencia > 0) ||
                (recompensaEvento != null && recompensaEvento > 0);
    }

    /**
     * Obtiene el nombre completo de los datos (prioriza Excel)
     */
    private String obtenerNombreCompleto(Map<String, String> data) {
        String nombre = data.get("Excel_Nombre Completo");
        if (nombre == null || nombre.isEmpty()) {
            nombre = data.get("Excel_Nombre");
        }
        if (nombre == null || nombre.isEmpty()) {
            nombre = data.get("Excel_Nombre completo");
        }
        if (nombre == null || nombre.isEmpty()) {
            nombre = data.get("Excel_Streamer");
        }
        if (nombre == null || nombre.isEmpty()) {
            nombre = data.get("CSV_Nombre Completo");
        }
        if (nombre == null || nombre.isEmpty()) {
            nombre = data.get("CSV_Nombre");
        }
        if (nombre == null || nombre.isEmpty()) {
            nombre = data.get("Nombre Completo");
        }
        if (nombre == null || nombre.isEmpty()) {
            nombre = data.get("Nombre");
        }
        return nombre != null ? nombre : "Sin nombre";
    }

    /**
     * Obtiene un valor de los datos (busca en CSV y Excel)
     */
    private String obtenerValor(Map<String, String> data, String clave) {
        String valor = data.get("Excel_" + clave);
        if (valor == null || valor.isEmpty()) {
            valor = data.get("CSV_" + clave);
        }
        if (valor == null || valor.isEmpty()) {
            valor = data.get(clave);
        }
        return valor;
    }

    /**
     * Extrae un número de los datos
     */
    private Double extraerNumero(Map<String, String> data, String clave) {
        String valor = obtenerValor(data, clave);
        if (valor == null || valor.isEmpty()) {
            return null;
        }

        try {
            // Limpiar el string de caracteres no numéricos excepto punto y coma
            valor = valor.replaceAll("[^0-9.,]", "").replace(",", ".");
            return Double.parseDouble(valor);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Extrae un número probando múltiples claves (para soportar diferentes nombres
     * de campos)
     */
    private Double extraerNumeroMultiple(Map<String, String> data, String... claves) {
        for (String clave : claves) {
            Double valor = extraerNumero(data, clave);
            if (valor != null) {
                return valor;
            }
        }
        return null;
    }

    /**
     * Extrae un entero de los datos
     */
    private Integer extraerEntero(Map<String, String> data, String clave) {
        Double numero = extraerNumero(data, clave);
        return numero != null ? numero.intValue() : null;
    }

    /**
     * Determina la fuente del dato (CSV, Excel o Ambos)
     */
    private String determinarFuente(Map<String, String> data) {
        boolean tieneCsv = data.keySet().stream().anyMatch(k -> k.startsWith("CSV_"));
        boolean tieneExcel = data.keySet().stream().anyMatch(k -> k.startsWith("Excel_"));

        if (tieneCsv && tieneExcel)
            return "Ambos";
        if (tieneExcel)
            return "Excel";
        if (tieneCsv)
            return "CSV";
        return "Desconocido";
    }

    @Transactional
    public void actualizarPorcentajes(String periodoComparacion, String sheet, Double descuento, Double p1, Double p2) {
        List<HistoricoIngreso> registros = historicoRepository.findByPeriodoComparacionOrderByFechaRegistroDesc(periodoComparacion);
        String targetSheet = sheet.trim().toUpperCase();
        for (HistoricoIngreso reg : registros) {
            if (targetSheet.equals(normalizeSheet(reg.getSheet()))) {
                if (descuento != null) {
                    reg.setPorcentajeDescuento(descuento);
                }
                if (p1 != null) {
                    reg.setPorcentaje1(p1);
                }
                if (p2 != null) {
                    reg.setPorcentaje2(p2);
                }
                historicoRepository.save(reg);
            }
        }
        logger.info("Actualizados porcentajes para el periodo '{}' y plataforma '{}': descuento={}, p1={}, p2={}", 
                periodoComparacion, sheet, descuento, p1, p2);
    }

    private String normalizeSheet(String sheet) {
        if (sheet == null) return "";
        return sheet.trim().toUpperCase();
    }

    @jakarta.annotation.PostConstruct
    @Transactional
    public void migrarPorcentajesNulos() {
        logger.info("Verificando registros del histórico con porcentajes nulos...");
        List<HistoricoIngreso> registros = historicoRepository.findAll();
        int actualizados = 0;
        for (HistoricoIngreso reg : registros) {
            String sheet = reg.getSheet();
            boolean modificado = false;
            if (sheet == null || sheet.trim().isEmpty()) {
                sheet = "SALSA";
                reg.setSheet("SALSA");
                modificado = true;
            }
            sheet = sheet.trim().toUpperCase();
            if ("SALSA".equals(sheet) && reg.getPorcentajeDescuento() == null) {
                reg.setPorcentajeDescuento(60.0);
                modificado = true;
            } else if ("LIVEJOY".equals(sheet)) {
                if (reg.getPorcentaje1() == null) {
                    reg.setPorcentaje1(12.0);
                    modificado = true;
                }
                if (reg.getPorcentaje2() == null) {
                    reg.setPorcentaje2(40.0);
                    modificado = true;
                }
            } else if ("OLIVE".equals(sheet)) {
                if (reg.getPorcentaje1() == null) {
                    reg.setPorcentaje1(60.0);
                    modificado = true;
                }
                if (reg.getPorcentaje2() == null) {
                    reg.setPorcentaje2(40.0);
                    modificado = true;
                }
            }
            if (modificado) {
                historicoRepository.save(reg);
                actualizados++;
            }
        }
        if (actualizados > 0) {
            logger.info("Migración completada. Se actualizaron {} registros con porcentajes por defecto.", actualizados);
        } else {
            logger.info("No se encontraron registros con porcentajes nulos.");
        }
    }
}
