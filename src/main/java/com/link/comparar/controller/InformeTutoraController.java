package com.link.comparar.controller;

import com.link.comparar.service.HistoricoService;
import com.link.comparar.service.InformeTutoraService;
import com.link.comparar.model.HistoricoIngreso;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.*;

@Controller
public class InformeTutoraController {
    private final HistoricoService historico;
    private final InformeTutoraService informes;
    public InformeTutoraController(HistoricoService historico, InformeTutoraService informes) {
        this.historico = historico; this.informes = informes;
    }
    @GetMapping("/historico/informe-tutora")
    public String formulario(@RequestParam(defaultValue="") String tutora, Model model) {
        cargar(model, tutora);
        return "informe-tutora";
    }
    private void cargar(Model model, String tutora) {
        List<HistoricoIngreso> registros = historico.obtenerTodosLosRegistros();
        Set<String> tutoras = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        registros.forEach(r -> tutoras.add(informes.tutora(r)));
        model.addAttribute("tutoras", tutoras);
        model.addAttribute("tutora", tutora);
        model.addAttribute("periodos", informes.periodos(registros.stream().filter(r -> informes.tutora(r).equalsIgnoreCase(tutora)).toList()));
        model.addAttribute("sinTutora", InformeTutoraService.SIN_TUTORA.equals(tutora));
    }
    @PostMapping("/historico/informe-tutora")
    public Object descargar(@RequestParam String tutora,
                            @RequestParam(defaultValue="") String destinataria,
                            @RequestParam(required=false) List<String> seleccion,
                            @RequestParam Map<String,String> parametros, Model model) throws Exception {
        try {
            Map<String, LocalDate> fechas = new LinkedHashMap<>();
            if (seleccion != null) for (String indice : seleccion) {
                String clave = parametros.get("periodo_" + indice);
                String fecha = parametros.get("fecha_" + indice);
                if (clave == null || fecha == null || fecha.isBlank())
                    throw new IllegalArgumentException("Indica el lunes de cierre de cada nómina seleccionada.");
                // Los formularios HTML normalizan los saltos de línea a CRLF.
                fechas.put(clave.replace("\r\n", "\n"), LocalDate.parse(fecha));
            }
            if (InformeTutoraService.SIN_TUTORA.equals(tutora) && destinataria.isBlank())
                throw new IllegalArgumentException("Escribe el nombre de la tutora destinataria y selecciona únicamente sus nóminas.");
            var informe = informes.preparar(historico.obtenerTodosLosRegistros(), tutora, fechas);
            if (InformeTutoraService.SIN_TUTORA.equals(tutora))
                informe = new InformeTutoraService.Informe(destinataria.trim(), informe.actual(), informe.semanas(), informe.ausentes(), informe.continuan(), informe.soloActual(), informe.avisos());
            return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"informe-tutora-"+informe.actual()+".xlsx\"")
                    .header(HttpHeaders.CACHE_CONTROL, "no-store")
                    .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                    .body(informes.excel(informe, fechas));
        } catch (IllegalArgumentException | java.time.format.DateTimeParseException e) {
            cargar(model, tutora);
            model.addAttribute("error", e instanceof java.time.format.DateTimeParseException ? "Revisa las fechas de las nóminas." : e.getMessage());
            model.addAttribute("seleccionados", seleccion == null ? List.of() : seleccion);
            model.addAttribute("valores", parametros);
            model.addAttribute("destinataria", destinataria);
            return "informe-tutora";
        }
    }
}
