package com.link.comparar.service;

import com.link.comparar.model.ComparisonResult;
import com.link.comparar.model.FileRecord;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;
import java.util.regex.Matcher;

@Service
public class FileComparisonService {

    private static final Logger logger = LoggerFactory.getLogger(FileComparisonService.class);

    /**
     * Extrae registros completos desde un archivo CSV o Excel con autodetección
     */
    public Map<String, FileRecord> extractRecordsFromCsv(MultipartFile file) throws IOException {
        String filename = file.getOriginalFilename();
        if (filename != null && (filename.toLowerCase(Locale.ROOT).endsWith(".xlsx") || filename.toLowerCase(Locale.ROOT).endsWith(".xls"))) {
            return extractRecordsFromSalsaOrGenericExcel(file);
        }

        // Leemos el contenido una sola vez para poder inspeccionarlo y luego parsearlo
        byte[] content = file.getBytes();

        String textContent = new String(content, StandardCharsets.UTF_8);
        if ((textContent.contains("\t") || textContent.contains("  ")) && 
            (textContent.toLowerCase().contains("id:") || textContent.toLowerCase().contains("id ") || textContent.toLowerCase().contains("streamer") || textContent.toLowerCase().contains("monedas"))) {
            return parsePastedTable(textContent);
        }

        Map<String, FileRecord> records = new HashMap<>();

        char delimiter = detectDelimiter(content);
        logger.info("CSV delimitador detectado: '{}'", delimiter == '\t' ? "TAB" : String.valueOf(delimiter));

        // Detectar si es un archivo OLIVE (tiene formato especial con resumen al
        // inicio)
        int headerRowIndex = detectHeaderRowForOlive(content, delimiter);
        logger.info("Fila de encabezado detectada en índice: {}", headerRowIndex);

        // Si es un archivo OLIVE, saltar las filas de resumen
        BufferedReader reader = new BufferedReader(
                new InputStreamReader(new ByteArrayInputStream(content), StandardCharsets.UTF_8));

        // Saltar líneas hasta llegar al encabezado real
        for (int i = 0; i < headerRowIndex - 1; i++) {
            try {
                reader.readLine();
            } catch (IOException e) {
                logger.warn("Error al saltar líneas de resumen: {}", e.getMessage());
            }
        }

        try (CSVParser csvParser = new CSVParser(reader,
                CSVFormat.DEFAULT.builder()
                        .setDelimiter(delimiter)
                        .setHeader()
                        .setSkipHeaderRecord(true)
                        .setIgnoreHeaderCase(true)
                        .setTrim(true)
                        .setIgnoreEmptyLines(true)
                        .setAllowMissingColumnNames(true)
                        .setQuote('"')
                        .build())) {

            Map<String, Integer> headerMap = csvParser.getHeaderMap();
            logger.info("CSV Headers detectados: {}", headerMap.keySet());

            // Detectar si es un archivo OLIVE basándose en los headers
            boolean isOliveFile = headerMap.keySet().stream()
                    .anyMatch(h -> h.toLowerCase().contains("redeemable") ||
                            h.toLowerCase().contains("streamers income") ||
                            h.toLowerCase().contains("agency payment"));

            // Detectar si es un archivo LIVEJOY basándose en los headers
            boolean isLivejoyFile = headerMap.keySet().stream()
                    .anyMatch(h -> h.toLowerCase().contains("loyalty") ||
                            h.toLowerCase().contains("loyalty credits"));

            if (isOliveFile) {
                logger.info("Detectado archivo OLIVE - Solo se mostrarán campos específicos de OLIVE");
            }
            
            if (isLivejoyFile) {
                logger.info("Detectado archivo LIVEJOY - Se excluirán Loyalty Credits, Bonos de Streamers y Bonus");
            }

            for (CSVRecord record : csvParser) {
                Map<String, String> data = new LinkedHashMap<>();

                String rawId = getIdFromRecord(record, headerMap);
                if (rawId == null || rawId.trim().isEmpty()) {
                    // No se pudo detectar ID en esta fila, continuar
                    continue;
                }

                String cleanId = cleanId(rawId);
                if (cleanId.isEmpty()) {
                    continue;
                }

                // Extraer solo los campos importantes y con nombres legibles
                for (String header : headerMap.keySet()) {
                    String value = safeGet(record, header);
                    if (value != null && !value.trim().isEmpty()) {
                        String displayName = getDisplayName(header);
                        if (displayName != null) {
                            String trimmedValue = value.trim();
                            if (trimmedValue.contains(".")) {
                                try {
                                    double parsed = Double.parseDouble(trimmedValue.replace("$", "").replace(",", ""));
                                    double rounded = java.math.BigDecimal.valueOf(parsed)
                                            .setScale(2, java.math.RoundingMode.HALF_UP)
                                            .doubleValue();
                                    trimmedValue = String.format(Locale.US, "%.2f", rounded);
                                } catch (Exception ignored) {
                                }
                            }

                            // Si es archivo OLIVE, solo mostrar los campos específicos de OLIVE
                            if (isOliveFile) {
                                if (displayName.equals("Puntos Canjeables") ||
                                        displayName.equals("Ingresos Streamer") ||
                                        displayName.equals("Nivel") || displayName.equals("Tasa Olive") ||
                                        displayName.equals("Pago Agencia") ||
                                        displayName.equals("Bonus Revenue")) {
                                    data.put(displayName, trimmedValue);
                                }
                            } else {
                                // Excluir Loyalty Credits, Bonos de Streamers y Bonus si es LIVEJOY
                                if (isLivejoyFile && 
                                    (displayName.equals("Loyalty Credits") || 
                                     displayName.equals("Bonos de Streamers") || 
                                     displayName.equals("Bonus"))) {
                                    continue;
                                }
                                // Para archivos CSV (SALSA), excluir Balance, Monedas y Total
                                if (displayName.equals("Balance") || 
                                    displayName.equals("Monedas") || 
                                    displayName.equals("Total")) {
                                    continue;
                                }
                                data.put(displayName, trimmedValue);
                            }
                        }
                    }
                }

                FileRecord fileRecord = new FileRecord(cleanId, data, "CSV");
                if(records.put(cleanId, fileRecord)!=null)fileRecord.markRepeated();
                logger.debug("CSV Record agregado - ID: {}, Data: {}", cleanId, data);
            }
        }

        logger.info("Total registros extraídos del CSV: {}", records.size());
        return records;
    }

    /**
     * Extrae registros desde un reporte de SALSA u otro reporte primario en formato Excel (.xlsx/.xls)
     */
    public Map<String, FileRecord> extractRecordsFromSalsaOrGenericExcel(MultipartFile file) throws IOException {
        Map<String, FileRecord> records = new LinkedHashMap<>();
        Workbook workbook = null;
        String originalName = file.getOriginalFilename();

        try {
            if (originalName != null && originalName.toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
                workbook = new XSSFWorkbook(file.getInputStream());
            } else {
                workbook = new HSSFWorkbook(file.getInputStream());
            }

            for (int sheetIndex = 0; sheetIndex < workbook.getNumberOfSheets(); sheetIndex++) {
                Sheet sheet = workbook.getSheetAt(sheetIndex);
                if (sheet == null) continue;

                int headerRowIndex = -1;
                int nameOrIdCol = -1;
                int totalCoinsCol = -1;
                int bonoTopCol = -1;
                int pagoAgenciaCol = -1;

                // Buscar la fila de encabezados verdaderos (debe contener NOMBRE STREAMER y alguna columna de monedas/pago/match)
                for (int r = 0; r <= Math.min(40, sheet.getLastRowNum()); r++) {
                    Row row = sheet.getRow(r);
                    if (row == null) continue;

                    boolean hasStreamerCol = false;
                    boolean hasCoinsOrPaymentCol = false;

                    for (Cell cell : row) {
                        String cellVal = getCellValueAsString(cell).toLowerCase(Locale.ROOT).trim();
                        if (cellVal.equals("nombre streamer") || (cellVal.contains("streamer") && !cellVal.contains("cobraron")) || cellVal.equalsIgnoreCase("id")) {
                            hasStreamerCol = true;
                        }
                        if (cellVal.contains("total coins") || cellVal.contains("this week coins") || cellVal.contains("pago agencia") || cellVal.contains("match") || cellVal.contains("coins")) {
                            hasCoinsOrPaymentCol = true;
                        }
                    }

                    if (hasStreamerCol && hasCoinsOrPaymentCol) {
                        headerRowIndex = r;
                        for (Cell cell : row) {
                            String cellVal = getCellValueAsString(cell).toLowerCase(Locale.ROOT).trim();
                            if (cellVal.equals("nombre streamer") || (cellVal.contains("streamer") && !cellVal.contains("cobraron")) || cellVal.equalsIgnoreCase("id")) {
                                nameOrIdCol = cell.getColumnIndex();
                            } else if (cellVal.contains("total coins") || cellVal.contains("this week coins") || cellVal.equals("total de monedas")) {
                                totalCoinsCol = cell.getColumnIndex();
                            } else if (cellVal.contains("bono top") || cellVal.contains("bonus top")) {
                                bonoTopCol = cell.getColumnIndex();
                            } else if (cellVal.contains("pago agencia") || cellVal.contains("agency payment")) {
                                pagoAgenciaCol = cell.getColumnIndex();
                            }
                        }
                        break;
                    }
                }

                logger.info("Excel SALSA - Fila de encabezado detectada en índice: {}, Columna Nombre/ID: {}, Total Coins: {}, Pago Agencia: {}", 
                        headerRowIndex, nameOrIdCol, totalCoinsCol, pagoAgenciaCol);

                // Si no se encontró fila de encabezado especial de SALSA, fallback al método estándar de Excel
                if (headerRowIndex == -1 || nameOrIdCol == -1) {
                    Map<String, FileRecord> fallback = extractRecordsFromExcel(file);
                    records.putAll(fallback);
                    return records;
                }

                // Recorrer filas de datos
                Pattern idRegex = Pattern.compile("(?i)ID:\\s*(\\d+)");
                for (int r = headerRowIndex + 1; r <= sheet.getLastRowNum(); r++) {
                    Row row = sheet.getRow(r);
                    if (row == null) continue;

                    Cell nameCell = row.getCell(nameOrIdCol);
                    if (nameCell == null) continue;

                    String nameCellStr = getCellValueAsString(nameCell).trim();
                    if (nameCellStr.isEmpty()) continue;

                    // Extraer ID
                    String cleanIdVal = "";
                    Matcher matcher = idRegex.matcher(nameCellStr);
                    if (matcher.find()) {
                        cleanIdVal = matcher.group(1);
                    } else {
                        cleanIdVal = cleanId(nameCellStr);
                    }

                    if (cleanIdVal.isEmpty()) continue;

                    // Extraer Nombre
                    String nombreVal = nameCellStr;
                    Matcher nameMatcher = idRegex.matcher(nameCellStr);
                    if (nameMatcher.find()) {
                        nombreVal = nameCellStr.substring(0, nameMatcher.start()).replaceAll("(?i)id:?\\s*$", "").trim();
                    }
                    if (nombreVal.isEmpty()) {
                        nombreVal = "Streamer " + cleanIdVal;
                    }

                    String totalCoinsVal = totalCoinsCol != -1 ? getCellValueAsString(row.getCell(totalCoinsCol)).replaceAll("[^0-9.]", "").trim() : "0";
                    String bonoTopVal = bonoTopCol != -1 ? getCellValueAsString(row.getCell(bonoTopCol)).replaceAll("[^0-9.]", "").trim() : "0";
                    String pagoAgenciaVal = pagoAgenciaCol != -1 ? getCellValueAsString(row.getCell(pagoAgenciaCol)).replaceAll("[^0-9.]", "").trim() : "0";

                    Map<String, String> data = new LinkedHashMap<>();
                    data.put("Sheet", "SALSA");
                    data.put("Nombre Completo", nombreVal);
                    data.put("Total de Monedas", totalCoinsVal.isEmpty() ? "0" : totalCoinsVal);
                    data.put("Bonus Top 100", bonoTopVal.isEmpty() ? "0" : bonoTopVal);
                    data.put("Bono de Agencia $", pagoAgenciaVal.isEmpty() ? "0" : pagoAgenciaVal);

                    FileRecord account=new FileRecord(cleanIdVal, data, "CSV");
                    if(records.put(cleanIdVal,account)!=null)account.markRepeated();
                }
            }
        } finally {
            if (workbook != null) {
                workbook.close();
            }
        }

        logger.info("Total registros extraídos del Excel SALSA: {}", records.size());
        return records;
    }

    /**
     * Extrae registros completos desde un archivo Excel (.xlsx o .xls)
     */
    public Map<String, FileRecord> extractRecordsFromExcel(MultipartFile file) throws IOException {
        return extractRecordsFromExcel(file, null);
    }
    private Map<String, FileRecord> extractRecordsFromExcel(MultipartFile file, String app) throws IOException {
        Map<String, FileRecord> records = new HashMap<>();

        // Hojas que deseamos procesar (case-insensitive)
        List<String> targetSheets = Arrays.asList("LIVEJOY", "SALSA", "Olive");
        Set<String> normalizedTargets = new HashSet<>();
        for (String s : targetSheets) {
            normalizedTargets.add(s.toLowerCase(Locale.ROOT));
        }

        Workbook workbook = null;
        try {
            String filename = file.getOriginalFilename();
            String tutora = "";
            if (filename != null) {
                int lastDot = filename.lastIndexOf('.');
                if (lastDot > 0) {
                    tutora = filename.substring(0, lastDot);
                } else {
                    tutora = filename;
                }
            }

            if (filename != null && filename.toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
                workbook = new XSSFWorkbook(file.getInputStream());
            } else {
                workbook = new HSSFWorkbook(file.getInputStream());
            }

            logger.info("Excel - Total de hojas en archivo: {}", workbook.getNumberOfSheets());

            for (int sheetIndex = 0; sheetIndex < workbook.getNumberOfSheets(); sheetIndex++) {
                Sheet sheet = workbook.getSheetAt(sheetIndex);
                String sheetName = sheet.getSheetName();
                String normalizedSheetName = sheetName.toLowerCase(Locale.ROOT).trim();
                if (app != null && !app.equalsIgnoreCase(normalizedSheetName)) continue;

                if (!normalizedTargets.contains(normalizedSheetName)) {
                    logger.debug("Ignorando hoja '{}' (no está en la lista objetivo)", sheetName);
                    continue; // Solo procesamos las hojas solicitadas
                }

                logger.info("Procesando hoja objetivo: '{}'", sheetName);

                // Encabezados de esta hoja
                Row headerRow = sheet.getRow(0);
                int idColumnIndex = -1;
                List<String> headers = new ArrayList<>();

                if (headerRow != null) {
                    for (Cell cell : headerRow) {
                        String headerValue = getCellValueAsString(cell).trim();
                        headers.add(headerValue);
                        if (headerValue.equalsIgnoreCase("id")) {
                            idColumnIndex = cell.getColumnIndex();
                            logger.info("Hoja '{}' - Columna ID encontrada en posición: {}", sheetName, idColumnIndex);
                        }
                    }
                }

                if (idColumnIndex == -1) {
                    idColumnIndex = 0; // fallback
                    logger.info("Hoja '{}' - No se encontró columna 'ID', usando la columna 0", sheetName);
                }

                // Filas de datos
                for (int i = 1; i <= sheet.getLastRowNum(); i++) {
                    Row row = sheet.getRow(i);
                    if (row == null)
                        continue;

                    Cell idCell = row.getCell(idColumnIndex);
                    if (idCell == null)
                        continue;

                    String rawId = getCellValueAsString(idCell).trim();
                    if (rawId.isEmpty())
                        continue;

                    String cleanId = cleanId(rawId);
                    if (cleanId.isEmpty())
                        continue;

                    Map<String, String> data = new LinkedHashMap<>();
                    data.put("Sheet", canonicalSheetName(normalizedSheetName)); // guardar hoja canónica
                    data.put("NombreTutora", tutora);

                    for (int j = 0; j < headers.size(); j++) {
                        Cell cell = row.getCell(j);
                        if (cell == null)
                            continue;
                        String value = getCellValueAsString(cell).trim();
                        if (value.isEmpty())
                            continue;
                        // Mostrar "Bonus Top 100" específicamente para la hoja SALSA
                        String headerName = headers.get(j);
                        String normalizedHeader = headerName == null ? "" : headerName.toLowerCase(Locale.ROOT).trim();
                        boolean salsaBonusTop = normalizedSheetName.equals("salsa") &&
                                (normalizedHeader.contains("bonus top 100") ||
                                        (normalizedHeader.contains("bonus") && normalizedHeader.contains("top")
                                                && normalizedHeader.contains("100")));

                        if (salsaBonusTop) {
                            data.put("Bonus Top 100", value);
                            continue;
                        }

                        String displayName = getDisplayName(headerName);
                        if (app != null && "Fecha".equals(displayName) && cell.getCellType() == CellType.NUMERIC
                                && cell.getNumericCellValue() > 30000 && cell.getNumericCellValue() < 70000)
                            value = DateUtil.getLocalDateTime(cell.getNumericCellValue()).toLocalDate().toString();
                        if (displayName != null) {
                            // Excluir Balance, Monedas y Total de la hoja SALSA
                            if (normalizedSheetName.equals("salsa") && 
                                (displayName.equals("Balance") || 
                                 displayName.equals("Monedas") || 
                                 displayName.equals("Total"))) {
                                continue;
                            }
                            // Excluir Loyalty Credits, Bonos de Streamers y Bonus de la hoja LIVEJOY
                            if (normalizedSheetName.equals("livejoy") && 
                                (displayName.equals("Loyalty Credits") || 
                                 displayName.equals("Bonos de Streamers") || 
                                 displayName.equals("Bonus"))) {
                                continue;
                            }
                            data.put(displayName, value);
                        }
                    }

                    if (records.containsKey(cleanId)) {
                        // Merge: evitar perder info si el mismo ID aparece en otra hoja.
                        FileRecord existing = records.get(cleanId);
                        if(app!=null)existing.markRepeated();
                        Map<String, String> existingData = existing.getData();
                        // Añadir solo campos nuevos (prefijando si ya existe la clave)
                        for (Map.Entry<String, String> entry : data.entrySet()) {
                            String key = entry.getKey();
                            String value = entry.getValue();
                            if (!existingData.containsKey(key)) {
                                existingData.put(key, value);
                            } else if (!Objects.equals(existingData.get(key), value)) {
                                // Si la clave existe con distinto valor, crear una variante con prefijo de hoja
                                String mergedKey = sheetName + "_" + key;
                                if (!existingData.containsKey(mergedKey)) {
                                    existingData.put(mergedKey, value);
                                }
                            }
                        }
                        logger.debug("ID '{}' ya existía; datos combinados desde hoja '{}'", cleanId, sheetName);
                    } else {
                        FileRecord fileRecord = new FileRecord(cleanId, data, "Excel");
                        records.put(cleanId, fileRecord);
                        logger.debug("Excel Record agregado - Hoja: {}, ID: {}, Data: {}", sheetName, cleanId, data);
                    }
                }
            }
        } finally {
            if (workbook != null) {
                workbook.close();
            }
        }

        logger.info("Total registros extraídos del Excel (todas las hojas objetivo): {}", records.size());
        return records;
    }

    /**
     * Compara múltiples archivos CSV y Excel
     */
    public ComparisonResult compareFiles(MultipartFile[] csvFiles, MultipartFile[] excelFiles) throws IOException {
        return compareFiles(csvFiles, excelFiles, null);
    }
    public ComparisonResult compareFiles(MultipartFile[] csvFiles, MultipartFile[] excelFiles, String app) throws IOException {
        // Combinar todos los registros CSV (fusionando datos de IDs duplicados)
        Map<String, FileRecord> csvRecords = new HashMap<>();
        for (MultipartFile csvFile : csvFiles) {
            if (csvFile != null && !csvFile.isEmpty()) {
                logger.info("Procesando archivo CSV: {}", csvFile.getOriginalFilename());
                Map<String, FileRecord> records = extractRecordsFromCsv(csvFile);

                // Fusionar registros en lugar de sobrescribir
                for (Map.Entry<String, FileRecord> entry : records.entrySet()) {
                    String id = entry.getKey();
                    FileRecord nuevoRecord = entry.getValue();

                    if (csvRecords.containsKey(id)) {
                        // Ya existe, fusionar datos
                        FileRecord existente = csvRecords.get(id);
                        Map<String, String> datosFusionados = new LinkedHashMap<>(existente.getData());

                        // Agregar/sobrescribir con nuevos datos no vacíos
                        nuevoRecord.getData().forEach((key, value) -> {
                            if (value != null && !value.trim().isEmpty()) {
                                datosFusionados.put(key, value);
                            }
                        });

                        csvRecords.put(id, new FileRecord(id, datosFusionados, "CSV"));
                    } else {
                        csvRecords.put(id, nuevoRecord);
                    }
                }
            }
        }

        // Combinar todos los registros Excel (fusionando datos de IDs duplicados)
        Map<String, FileRecord> excelRecords = new HashMap<>();
        for (MultipartFile excelFile : excelFiles) {
            if (excelFile != null && !excelFile.isEmpty()) {
                logger.info("Procesando archivo Excel: {}", excelFile.getOriginalFilename());
                Map<String, FileRecord> records = extractRecordsFromExcel(excelFile, app);

                // Fusionar registros en lugar de sobrescribir
                for (Map.Entry<String, FileRecord> entry : records.entrySet()) {
                    String id = entry.getKey();
                    FileRecord nuevoRecord = entry.getValue();

                    if (excelRecords.containsKey(id)) {
                        // Ya existe, fusionar datos
                        FileRecord existente = excelRecords.get(id);
                        Map<String, String> datosFusionados = new LinkedHashMap<>(existente.getData());

                        // Agregar/sobrescribir con nuevos datos no vacíos
                        nuevoRecord.getData().forEach((key, value) -> {
                            if (value != null && !value.trim().isEmpty()) {
                                datosFusionados.put(key, value);
                            }
                        });

                        excelRecords.put(id, new FileRecord(id, datosFusionados, "Excel"));
                    } else {
                        excelRecords.put(id, nuevoRecord);
                    }
                }
            }
        }

        Set<String> csvIds = csvRecords.keySet();
        Set<String> excelIds = excelRecords.keySet();

        logger.info("=== COMPARACIÓN MÚLTIPLE ===");
        logger.info("Total archivos CSV procesados: {}", csvFiles.length);
        logger.info("Total archivos Excel procesados: {}", excelFiles.length);
        logger.info("Total IDs únicos en CSV: {}", csvIds.size());
        logger.info("Total IDs únicos en Excel: {}", excelIds.size());

        // IDs que coinciden en ambos archivos
        Set<String> matchingIds = new HashSet<>(csvIds);
        matchingIds.retainAll(excelIds);
        logger.info("IDs coincidentes: {}", matchingIds.size());

        // IDs solo en CSV
        Set<String> onlyInCsv = new HashSet<>(csvIds);
        onlyInCsv.removeAll(excelIds);
        logger.info("IDs solo en CSV: {}", onlyInCsv.size());

        // IDs solo en Excel
        Set<String> onlyInExcel = new HashSet<>(excelIds);
        onlyInExcel.removeAll(csvIds);
        logger.info("IDs solo en Excel: {}", onlyInExcel.size());

        // Convertir a listas ordenadas
        List<String> matchingList = new ArrayList<>(matchingIds);
        List<String> onlyInCsvList = new ArrayList<>(onlyInCsv);
        List<String> onlyInExcelList = new ArrayList<>(onlyInExcel);

        Collections.sort(matchingList);
        Collections.sort(onlyInCsvList);
        Collections.sort(onlyInExcelList);

        // Crear lista de registros coincidentes con todos los datos
        List<FileRecord> matchingRecords = new ArrayList<>();
        for (String id : matchingList) {
            FileRecord csvRecord = csvRecords.get(id);
            FileRecord excelRecord = excelRecords.get(id);

            // Combinar datos de ambos archivos
            Map<String, String> combinedData = new LinkedHashMap<>();

            if (csvRecord != null && csvRecord.getData() != null) {
                csvRecord.getData().forEach((key, value) -> combinedData.put("CSV_" + key, value));
            }

            if (excelRecord != null && excelRecord.getData() != null) {
                excelRecord.getData().forEach((key, value) -> combinedData.put("Excel_" + key, value));
            }

            FileRecord matchingRecord = new FileRecord(id, combinedData, "Coincidente");
            matchingRecords.add(matchingRecord);
        }

        ComparisonResult result = new ComparisonResult(matchingList, onlyInCsvList, onlyInExcelList);
        result.setMatchingRecords(matchingRecords);
        if (app != null) {
            result.setCsvRecordsMap(csvRecords);
            result.setExcelRecordsMap(excelRecords);
        }

        return result;
    }

    /**
     * Compara los registros de dos archivos (método original mantenido para
     * compatibilidad)
     */
    public ComparisonResult compareFiles(MultipartFile csvFile, MultipartFile excelFile) throws IOException {
        Map<String, FileRecord> csvRecords = extractRecordsFromCsv(csvFile);
        Map<String, FileRecord> excelRecords = extractRecordsFromExcel(excelFile);

        Set<String> csvIds = csvRecords.keySet();
        Set<String> excelIds = excelRecords.keySet();

        logger.info("=== COMPARACIÓN ===");
        logger.info("Total IDs en CSV: {}", csvIds.size());
        logger.info("Total IDs en Excel: {}", excelIds.size());

        // IDs que coinciden en ambos archivos
        Set<String> matchingIds = new HashSet<>(csvIds);
        matchingIds.retainAll(excelIds);
        logger.info("IDs coincidentes: {}", matchingIds.size());

        // IDs solo en CSV
        Set<String> onlyInCsv = new HashSet<>(csvIds);
        onlyInCsv.removeAll(excelIds);
        logger.info("IDs solo en CSV: {}", onlyInCsv.size());

        // IDs solo en Excel
        Set<String> onlyInExcel = new HashSet<>(excelIds);
        onlyInExcel.removeAll(csvIds);
        logger.info("IDs solo en Excel: {}", onlyInExcel.size());

        // Convertir a listas ordenadas
        List<String> matchingList = new ArrayList<>(matchingIds);
        List<String> onlyInCsvList = new ArrayList<>(onlyInCsv);
        List<String> onlyInExcelList = new ArrayList<>(onlyInExcel);

        Collections.sort(matchingList);
        Collections.sort(onlyInCsvList);
        Collections.sort(onlyInExcelList);

        // Crear lista de registros coincidentes con todos los datos
        List<FileRecord> matchingRecords = new ArrayList<>();
        for (String id : matchingList) {
            FileRecord csvRecord = csvRecords.get(id);
            FileRecord excelRecord = excelRecords.get(id);

            // Combinar datos de ambos archivos
            Map<String, String> combinedData = new LinkedHashMap<>();

            if (csvRecord != null && csvRecord.getData() != null) {
                csvRecord.getData().forEach((key, value) -> combinedData.put("CSV_" + key, value));
            }

            if (excelRecord != null && excelRecord.getData() != null) {
                excelRecord.getData().forEach((key, value) -> combinedData.put("Excel_" + key, value));
            }

            FileRecord matchingRecord = new FileRecord(id, combinedData, "Coincidente");
            matchingRecords.add(matchingRecord);
        }

        ComparisonResult result = new ComparisonResult(matchingList, onlyInCsvList, onlyInExcelList);
        result.setMatchingRecords(matchingRecords);
        result.setCsvRecordsMap(csvRecords);
        result.setExcelRecordsMap(excelRecords);

        return result;
    }

    /**
     * Obtiene el valor de una celda como String
     */
    private String getCellValueAsString(Cell cell) {
        if (cell == null) {
            return "";
        }

        switch (cell.getCellType()) {
            case STRING:
                return cell.getStringCellValue();
            case NUMERIC:
                if (DateUtil.isCellDateFormatted(cell)) {
                    return cell.getDateCellValue().toString();
                } else {
                    // Convertir número a string sin notación científica
                    double numericValue = cell.getNumericCellValue();
                    if (numericValue == (long) numericValue) {
                        return String.valueOf((long) numericValue);
                    } else {
                        return String.valueOf(numericValue);
                    }
                }
            case BOOLEAN:
                return String.valueOf(cell.getBooleanCellValue());
            case FORMULA:
                // Para fórmulas, intentar obtener el valor calculado
                try {
                    return cell.getStringCellValue();
                } catch (IllegalStateException e) {
                    try {
                        double numericValue = cell.getNumericCellValue();
                        if (numericValue == (long) numericValue) {
                            return String.valueOf((long) numericValue);
                        } else {
                            return String.valueOf(numericValue);
                        }
                    } catch (IllegalStateException e2) {
                        return "";
                    }
                }
            default:
                return "";
        }
    }

    /**
     * Limpia un ID removiendo espacios, caracteres especiales y normalizando el
     * formato
     * Extrae solo los números del inicio del string
     */
    public String cleanId(String id) {
        if (id == null || id.trim().isEmpty()) {
            return "";
        }

        // Remover todos los espacios en blanco
        String cleaned = id.replaceAll("\\s+", "");

        // Si el ID es un número con decimales .0, remover los decimales
        if (cleaned.matches("\\d+\\.0+")) {
            cleaned = cleaned.substring(0, cleaned.indexOf('.'));
        }

        // Extraer solo los dígitos del inicio del string
        // Esto maneja casos como "279054954Elianamora" -> "279054954"
        StringBuilder numericId = new StringBuilder();
        for (char c : cleaned.toCharArray()) {
            if (Character.isDigit(c)) {
                numericId.append(c);
            } else {
                // Detenerse al encontrar el primer carácter no numérico
                break;
            }
        }

        return numericId.toString();
    }

    /**
     * Detecta en qué fila está el encabezado real para archivos OLIVE
     * Los archivos OLIVE tienen filas de resumen al inicio antes de los datos
     * tabulares
     */
    private int detectHeaderRowForOlive(byte[] content, char delimiter) throws IOException {
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new ByteArrayInputStream(content), StandardCharsets.UTF_8))) {
            String line;
            int lineNumber = 0;
            while ((line = br.readLine()) != null) {
                lineNumber++;
                // La fila de encabezado típicamente contiene "User ID"
                if (line.toLowerCase().contains("user id") || line.toLowerCase().contains("userid")) {
                    logger.info("Detectada fila de encabezado OLIVE en línea {}", lineNumber);
                    return lineNumber;
                }
            }
        }
        return 0; // Si no se detecta formato OLIVE, asumir formato normal
    }

    /**
     * Detecta el delimitador probable del CSV inspeccionando las primeras líneas.
     */
    private char detectDelimiter(byte[] content) throws IOException {
        char[] candidates = new char[] { ',', ';', '\t', '|' };
        int[] counts = new int[candidates.length];

        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new ByteArrayInputStream(content), StandardCharsets.UTF_8))) {
            String line;
            int lines = 0;
            while ((line = br.readLine()) != null && lines < 10) {
                if (line.trim().isEmpty())
                    continue;
                for (int i = 0; i < candidates.length; i++) {
                    counts[i] += countOccurrences(line, candidates[i]);
                }
                lines++;
            }
        }

        int maxIdx = 0;
        for (int i = 1; i < counts.length; i++) {
            if (counts[i] > counts[maxIdx])
                maxIdx = i;
        }
        // Por defecto, coma
        return counts[maxIdx] == 0 ? ',' : candidates[maxIdx];
    }

    private int countOccurrences(String s, char ch) {
        int c = 0;
        for (int i = 0; i < s.length(); i++)
            if (s.charAt(i) == ch)
                c++;
        return c;
    }

    /** Obtiene de forma robusta el ID de un registro CSV */
    private String getIdFromRecord(CSVRecord record, Map<String, Integer> headerMap) {
        // 1) Buscar columna cuyo header sugiera ser ID
        String[] idCandidates = new String[] { "id", "identificacion", "identificación", "documento", "cedula",
                "cédula", "dni", "rut", "nit" };

        for (String header : headerMap.keySet()) {
            String norm = normalize(header);
            for (String cand : idCandidates) {
                if (norm.equals(normalize(cand)) || norm.contains(normalize(cand))) {
                    String v = safeGet(record, header);
                    if (v != null && !v.isBlank())
                        return v;
                }
            }
        }

        // 2) Fallback: usar primera columna
        if (record.size() > 0) {
            String v = record.get(0);
            String cleaned = cleanId(v);
            if (!cleaned.isEmpty() && cleaned.length() >= 5)
                return v;
        }

        // 3) Fallback: buscar la primera celda que luzca como un ID numérico largo
        for (int i = 0; i < record.size(); i++) {
            String v = record.get(i);
            if (v == null)
                continue;
            String cleaned = cleanId(v);
            if (!cleaned.isEmpty() && cleaned.length() >= 5)
                return v;
        }
        return null;
    }

    private String safeGet(CSVRecord record, String header) {
        try {
            return record.get(header);
        } catch (Exception ex) {
            return null;
        }
    }

    private String normalize(String s) {
        String tmp = Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "");
        tmp = tmp.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        return tmp;
    }

    private String canonicalSheetName(String normalizedSheetName) {
        if (normalizedSheetName == null) {
            return "";
        }
        return switch (normalizedSheetName.trim()) {
            case "livejoy" -> "LIVEJOY";
            case "salsa" -> "SALSA";
            case "olive" -> "OLIVE";
            default -> normalizedSheetName.trim().toUpperCase(Locale.ROOT);
        };
    }

    /**
     * Traduce nombres de campos técnicos a nombres amigables para el usuario
     * Retorna null si el campo no debe mostrarse
     */
    private String getDisplayName(String fieldName) {
        if (fieldName == null)
            return null;

        // Evitar fallar con encabezados vacíos o en blanco
        if (fieldName.trim().isEmpty()) {
            return null;
        }

        String normalized = fieldName.toLowerCase().trim();

        // Campos que NO deben mostrarse (demasiado técnicos o irrelevantes)
        if (normalized.equals("id") ||
                normalized.contains("conversion") ||
                normalized.contains("malicious") ||
                normalized.contains("penalty") ||
                normalized.contains("bet") ||
                normalized.contains("turnover") ||
                normalized.contains("remaining") ||
                // Ocultar campos con $ que no son útiles
                normalized.contains("coin $") ||
                normalized.contains("match $") ||
                // Ocultar "coins" simple (mantener solo "total coins")
                normalized.equals("coins") ||
                // Ocultar métricas internas que el usuario no necesita ver
                normalized.equals("matchs") ||
                normalized.equals("matches") ||
                normalized.equals("required matchs") ||
                normalized.equals("required matches") ||
                normalized.equals("coincidencias") ||
                normalized.equals("requeridas")) {
            return null;
        }

        // Mapeo de nombres técnicos a nombres amigables en español
        Map<String, String> displayNames = new HashMap<>();

        // Nombres y usuarios
        displayNames.put("full name", "Nombre Completo");
        displayNames.put("name", "Nombre");
        displayNames.put("user", "Usuario");
        displayNames.put("username", "Usuario");
        displayNames.put("nombre completo", "Nombre Completo");
        displayNames.put("nombre", "Nombre");

        // Fechas y tiempo
        displayNames.put("week", "Semana");
        displayNames.put("fecha", "Fecha");
        displayNames.put("feacha", "Fecha"); // Corrección de error común en Excel
        displayNames.put("date", "Fecha");
        displayNames.put("time", "Hora");
        displayNames.put("hora", "Hora");

        // Contacto
        displayNames.put("numero de whatsapp", "WhatsApp");
        displayNames.put("numero de whatssap", "WhatsApp"); // Corrección de error común
        displayNames.put("whatsapp", "WhatsApp");
        displayNames.put("whatssap", "WhatsApp"); // Corrección de error común
        displayNames.put("phone", "Teléfono");
        displayNames.put("telefono", "Teléfono");
        displayNames.put("email", "Correo");
        displayNames.put("correo", "Correo");

        // Ubicación
        displayNames.put("pais", "País");
        displayNames.put("country", "País");
        displayNames.put("ciudad", "Ciudad");
        displayNames.put("city", "Ciudad");

        // Campos relacionados con monedas/balance
        displayNames.put("total coins", "Total de Monedas");
        displayNames.put("ingresos", "Ingresos");
        displayNames.put("income", "Ingresos");
        displayNames.put("numero", "WhatsApp");
        displayNames.put("número", "WhatsApp");
        displayNames.put("coins", "Monedas");
        displayNames.put("balance", "Balance");
        displayNames.put("total balance", "Balance Total");
        displayNames.put("saldo", "Saldo");
        displayNames.put("total", "Total");
        displayNames.put("amount", "Monto");
        displayNames.put("monto", "Monto");

        // Campos específicos de OLIVE
        displayNames.put("redeemable points", "Puntos Canjeables");
        displayNames.put("redeemable level", "Nivel Canjeable");
        displayNames.put("level", "Nivel");
        displayNames.put("exchange rate", "Tasa Olive");
        displayNames.put("streamers income", "Ingresos Streamer");
        displayNames.put("agency payment", "Pago Agencia");
        displayNames.put("bonus revenue", "Bonus Revenue");
        displayNames.put("agency commission", "Comisión Agencia");
        displayNames.put("total revenue", "Ingresos Totales");
        displayNames.put("agency paym", "Pago Agencia"); // Versión abreviada por si está truncado

        // Bonos y recompensas
        displayNames.put("agency bonus $", "Bono de Agencia $");
        displayNames.put("agency bonus", "Bono de Agencia");
        displayNames.put("event reward $", "Recompensa de Evento $");
        displayNames.put("event reward", "Recompensa de Evento");
        displayNames.put("bonus top 100", "Bonus Top 100");
        displayNames.put("loyalty credits", "Loyalty Credits");
        displayNames.put("bonos de streamers", "Bonos de Streamers");
        displayNames.put("streamers bonus", "Bonos de Streamers");
        displayNames.put("bonus", "Bonus");

        // Estados y otros
        displayNames.put("ok", "Estado");
        displayNames.put("status", "Estado");
        displayNames.put("estado", "Estado");
        displayNames.put("sheet", "Hoja");
        displayNames.put("idioma", "Idioma");
        displayNames.put("language", "Idioma");
        displayNames.put("salsa o café", "Tipo");
        displayNames.put("salsa o cafe", "Tipo");

        // Buscar coincidencia exacta
        String display = displayNames.get(normalized);
        if (display != null) {
            return display;
        }

        // Si contiene alguna palabra clave conocida, usar el nombre amigable
        for (Map.Entry<String, String> entry : displayNames.entrySet()) {
            if (normalized.contains(entry.getKey())) {
                return entry.getValue();
            }
        }

        // Para campos desconocidos pero que no están en la lista negra, capitalizar
        return fieldName.substring(0, 1).toUpperCase() + fieldName.substring(1);
    }



    private static final Pattern SALSA_ID = Pattern.compile("(?i)^(.*?)\\bID\\s*:?\\s*(\\d{5,})\\s*$");

    private static int salsaColumn(List<String> headers, String... aliases) {
        for (String alias : aliases) {
            int index = headers.indexOf(alias);
            if (index > 0 && headers.lastIndexOf(alias) == index) return index;
        }
        throw new IllegalArgumentException("Revisa la columna " + aliases[0] + " de Salsa. Copia la tabla completa o carga el Excel.");
    }

    private static String salsaValue(String value) {
        String number = value.replace("$", "").replace("\u00a0", "").trim();
        if (!number.matches("(?:\\d+|\\d{1,3}(?:,\\d{3})+)(?:\\.\\d+)?"))
            throw new IllegalArgumentException("Hay un valor incompleto o inválido en Salsa. Vuelve a copiar la tabla o carga el Excel.");
        return number.replace(",", "");
    }

    // Salsa can put the name, ID and remaining cells on three separate lines.
    private Map<String, FileRecord> readSalsaTable(String[] lines, int header) {
        var columns = Arrays.stream(lines[header].strip().split("\\t"))
                .map(v -> v.strip().toUpperCase(Locale.ROOT).replaceAll("\\s+", " ")).toList();
        int coins = salsaColumn(columns, "TOTAL COINS", "TOTAL DE MONEDAS", "TOTAL MONEDAS");
        int bonus = salsaColumn(columns, "BONO TOP", "BONUS TOP", "BONO TOP 100", "BONUS TOP 100");
        int agency = salsaColumn(columns, "PAGO AGENCIA", "AGENCY PAYMENT");
        Map<String, FileRecord> records = new HashMap<>();
        String previous = "";
        for (int i = header + 1; i < lines.length; i++) {
            if (lines[i].isBlank()) continue;
            String[] cells = lines[i].split("\\t", -1);
            Matcher id = SALSA_ID.matcher(cells[0].strip());
            if (!id.matches()) {
                previous = cells.length == 1 ? cells[0].strip() : "";
                continue;
            }
            String key = cleanId(id.group(2));
            String name = id.group(1).strip();
            if (name.isEmpty()) name = previous;
            previous = "";
            int offset = 0;
            if (cells.length == 1) {
                while (++i < lines.length && lines[i].isBlank()) { }
                cells = i < lines.length ? lines[i].split("\\t", -1) : new String[0];
                offset = 1;
            }
            if (cells.length + offset != columns.size())
                throw new IllegalArgumentException("La fila de Salsa del ID " + key + " está incompleta. Copia la tabla completa o carga el Excel.");
            Map<String,String> data = new LinkedHashMap<>();
            data.put("Sheet", "SALSA");
            data.put("Nombre Completo", name.isEmpty() ? "Streamer " + key : name);
            data.put("Total de Monedas", salsaValue(cells[coins - offset]));
            data.put("Bonus Top 100", salsaValue(cells[bonus - offset]));
            data.put("Bono de Agencia $", salsaValue(cells[agency - offset]));
            FileRecord record = new FileRecord(key, data, "CSV");
            if (records.put(key, record) != null) record.markRepeated();
        }
        if (records.isEmpty()) throw new IllegalArgumentException("No se encontraron IDs en la tabla de Salsa. Carga el Excel.");
        return records;
    }

    /**
     * Parsea el texto copiado y pegado directamente de la tabla de SALSA
     */
    public Map<String, FileRecord> parsePastedTable(String content) {
        Map<String, FileRecord> records = new HashMap<>();
        String[] lines = content.split("\\r?\\n");
        
        for (int h = 0; h < lines.length; h++) {
            String heading = lines[h].strip().toUpperCase(Locale.ROOT);
            if (heading.startsWith("NOMBRE STREAMER\t") && heading.contains("MATCH"))
                return readSalsaTable(lines, h);
        }
        logger.info("Detectado formato de tabla pegada. Procesando {} líneas...", lines.length);
        
        // Loguear las primeras 60 líneas para depurar en modo debug si es necesario
        for (int i = 0; i < Math.min(60, lines.length); i++) {
            logger.debug("Línea de depuración {}: '{}'", i, lines[i]);
        }

        java.util.regex.Pattern idPattern = java.util.regex.Pattern.compile("(?:id:?\\s*)?(\\d+)", java.util.regex.Pattern.CASE_INSENSITIVE);
        String lastLineWithoutTabs = "";

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) continue;

            // Si la línea no contiene delimitadores de columna, podría ser el nombre que se partió por un salto de línea
            if (!line.contains("\t") && !line.contains("  ") && line.split("\\s+").length <= 5 && !line.toLowerCase().contains("id")) {
                lastLineWithoutTabs = line;
                continue;
            }

            // Si la línea contiene los encabezados, la saltamos
            if (line.toLowerCase().contains("nombre streamer") || line.toLowerCase().contains("total monedas")) {
                continue;
            }

            // Detectar si la línea contiene un ID
            if (line.toLowerCase().contains("id")) {
                java.util.regex.Matcher matcher = idPattern.matcher(line);
                String foundId = "";
                int lastMatchStart = -1;
                
                while (matcher.find()) {
                    String match = matcher.group(1);
                    if (match.length() >= 5) {
                        foundId = match;
                        lastMatchStart = matcher.start();
                    }
                }
                
                if (foundId.isEmpty()) continue;
                String cleanId = cleanId(foundId);
                if (cleanId.isEmpty()) continue;

                // Detectar si esta línea es HORIZONTAL (contiene el ID y las columnas en la misma línea)
                boolean isHorizontal = line.contains("\t") || line.contains("  ");
                
                if (isHorizontal) {
                    // --- PARSEO HORIZONTAL ---
                    String[] parts = line.split("\\t");
                    if (parts.length < 8) {
                        parts = line.split("\\s{2,}");
                    }

                    if (parts.length >= 8) {
                        String firstCol = parts[0].trim();
                        String id = cleanId;
                        String nombre = "";
                        
                        java.util.regex.Matcher nameMatcher = idPattern.matcher(firstCol);
                        if (nameMatcher.find()) {
                            nombre = firstCol.substring(0, nameMatcher.start()).replaceAll("(?i)id:?\\s*$", "").trim();
                        }
                        if (nombre.isEmpty() && !lastLineWithoutTabs.isEmpty()) {
                            nombre = lastLineWithoutTabs;
                        }

                        Map<String, String> data = new LinkedHashMap<>();
                        data.put("Sheet", "SALSA");
                        data.put("Nombre Completo", nombre.isEmpty() ? "Streamer " + cleanId : nombre);
                        
                        if (parts.length > 8) {
                            String totalMonedas = parts[8].trim().replace(",", "");
                            data.put("Total de Monedas", totalMonedas);
                        } else if (parts.length > 7) {
                            String totalMonedas = parts[7].trim().replace(",", "");
                            data.put("Total de Monedas", totalMonedas);
                        }
                        
                        String pagoAgenciaHoriz = "0";
                        for (String part : parts) {
                            if (part.contains("$")) {
                                pagoAgenciaHoriz = part.replace("$", "").replace(",", "").trim();
                                break;
                            }
                        }
                        if ("0".equals(pagoAgenciaHoriz) && parts.length > 12) {
                            pagoAgenciaHoriz = parts[12].trim().replace("$", "").replace(",", "").trim();
                        }
                        data.put("Bono de Agencia $", pagoAgenciaHoriz);
                        
                        if (parts.length > 11) {
                            String bonoTop = parts[11].trim().replace("$", "").replace(",", "").trim();
                            data.put("Bonus Top 100", bonoTop);
                        } else {
                            data.put("Bonus Top 100", "0");
                        }

                        FileRecord fileRecord = new FileRecord(cleanId, data, "CSV");
                        if(records.put(cleanId,fileRecord)!=null)fileRecord.markRepeated();
                        logger.info("Registro horizontal extraído - ID: {}, Nombre: {}, Monedas: {}, Bono: {}, Pago: {}", 
                            cleanId, nombre, data.get("Total de Monedas"), data.get("Bonus Top 100"), data.get("Bono de Agencia $"));
                    }
                } else {
                    // --- PARSEO VERTICAL O HÍBRIDO ---
                    String nombre = "";
                    if (lastMatchStart > 0) {
                        // El nombre está en la misma línea antes del ID
                        nombre = line.substring(0, lastMatchStart).replaceAll("(?i)id:?\\s*$", "").trim();
                    }
                    
                    if (nombre.isEmpty() && i - 1 >= 0) {
                        // El nombre está en la línea anterior
                        String prev = lines[i - 1].trim();
                        if (prev.length() == 1 && i - 2 >= 0) {
                            nombre = lines[i - 2].trim();
                        } else if (prev.length() > 1 && !prev.toLowerCase().contains("cerrar") && !prev.toLowerCase().contains("reportes")) {
                            nombre = prev;
                        }
                    }
                    
                    Map<String, String> data = new LinkedHashMap<>();
                    data.put("Sheet", "SALSA");
                    data.put("Nombre Completo", nombre.isEmpty() ? "Streamer " + cleanId : nombre);
                    
                    // Verificar si los valores numéricos están tabulados en la siguiente línea o en vertical
                    if (i + 1 < lines.length) {
                        String nextLine = lines[i + 1].trim();
                        String[] parts = nextLine.split("\\t");
                        if (parts.length < 8) {
                            parts = nextLine.split("\\s{2,}");
                        }
                        
                        if (parts.length >= 8) {
                            // Los valores están tabulados en la siguiente línea
                            String totalMonedas = parts[7].trim().replace(",", "");
                            data.put("Total de Monedas", totalMonedas);
                            
                            String pagoAgencia = "0";
                            for (String part : parts) {
                                if (part.contains("$")) {
                                    pagoAgencia = part.replace("$", "").replace(",", "").trim();
                                    break;
                                }
                            }
                            if ("0".equals(pagoAgencia) && parts.length > 11) {
                                pagoAgencia = parts[11].trim().replace("$", "").replace(",", "").trim();
                            }
                            data.put("Bono de Agencia $", pagoAgencia);
                            
                            if (parts.length > 10) {
                                String bonoTop = parts[10].trim().replace("$", "").replace(",", "").trim();
                                data.put("Bonus Top 100", bonoTop);
                            } else {
                                data.put("Bonus Top 100", "0");
                            }
                            
                            i += 1; // avanzar 1 línea ya que los valores estaban en la siguiente
                        } else {
                            // Formato 100% vertical (una línea por celda)
                            if (i + 8 < lines.length) {
                                String totalMonedas = lines[i + 8].trim().replace(",", "");
                                data.put("Total de Monedas", totalMonedas);
                            }
                            
                            String pagoAgencia = "0";
                            for (int k = i + 1; k < Math.min(lines.length, i + 15); k++) {
                                if (lines[k].contains("$")) {
                                    pagoAgencia = lines[k].replace("$", "").replace(",", "").trim();
                                    break;
                                }
                            }
                            if ("0".equals(pagoAgencia) && i + 12 < lines.length) {
                                pagoAgencia = lines[i + 12].trim().replace("$", "").replace(",", "").trim();
                            }
                            data.put("Bono de Agencia $", pagoAgencia);
                            
                            if (i + 11 < lines.length) {
                                String bonoTop = lines[i + 11].trim().replace("$", "").replace(",", "").trim();
                                data.put("Bonus Top 100", bonoTop);
                            } else {
                                data.put("Bonus Top 100", "0");
                            }
                        }
                    }
                    
                    FileRecord fileRecord = new FileRecord(cleanId, data, "CSV");
                    if(records.put(cleanId,fileRecord)!=null)fileRecord.markRepeated();
                    logger.info("Registro extraído - ID: {}, Nombre: {}, Monedas: {}, Bono: {}, Pago: {}", 
                        cleanId, nombre, data.get("Total de Monedas"), data.get("Bonus Top 100"), data.get("Bono de Agencia $"));
                }
            }
            lastLineWithoutTabs = "";
        }
        
        logger.info("Total registros extraídos de la tabla pegada: {}", records.size());
        return records;
    }
}
