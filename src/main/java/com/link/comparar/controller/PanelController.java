package com.link.comparar.controller;

import com.link.comparar.service.PanelService;
import static com.link.comparar.service.PanelService.*;
import jakarta.servlet.http.HttpSession;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import java.security.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

@RestController
@RequestMapping("/panel/api")
public class PanelController {
    private final PanelService panel;
    public PanelController(PanelService panel){this.panel=panel;}
    static boolean admin(HttpSession s){return Boolean.TRUE.equals(s.getAttribute("historicoAutenticado"));}
    String scope(HttpSession s){
        if(admin(s))return null;
        String team=(String)s.getAttribute("panelTeam");
        if(team==null || panel.jdbc().queryForList("select team from p_team where active and team=? and secret=?",team,s.getAttribute("panelVersion")).isEmpty())
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        return team;
    }
    private String hash(String pass,byte[] salt) throws GeneralSecurityException {
        byte[] key=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(new PBEKeySpec(pass.toCharArray(),salt,600000,256)).getEncoded();
        return Base64.getEncoder().encodeToString(salt)+"."+Base64.getEncoder().encodeToString(key);
    }

    void login( Map<String,String> body,HttpSession s) throws GeneralSecurityException {
        String team=body.get("team").trim();
        var list=panel.jdbc().queryForList("select secret from p_team where team=? and active",String.class,team);
        String saved=list.isEmpty()?null:list.get(0);
        if(saved==null || !MessageDigest.isEqual(saved.getBytes(),hash(body.get("pass"),Base64.getDecoder().decode(saved.split("\\.")[0])).getBytes()))
            throw new IllegalArgumentException("Usuario o contraseña incorrectos.");
        s.removeAttribute("historicoAutenticado");
        s.setAttribute("panelTeam",team);
        s.setAttribute("panelVersion",saved);
    }
    @PostMapping("/logout")
    public void logout(HttpSession s){s.invalidate();}

    @GetMapping("/datos")
    public Map<String,Object> datos(HttpSession s,@RequestParam(defaultValue="false") boolean weekly){
        String team=scope(s);
        Map<String,Object> result=new HashMap<>();
        result.put("admin",team==null);
        result.put("team",team);
        result.put("coverage",panel.jdbc().queryForList("""
            select distinct cast(w as varchar) as cierre,app,team from p_member
            where (? is null or team=?)
            """,team,team));
        if(weekly && team==null){
            var weeks=panel.jdbc().queryForList("""
                select distinct cast(w as varchar) from p_member where (? is null or team=?)
                union select distinct cast(w as varchar) from p_pay where ? is null
                order by 1 desc
                """,String.class,team,team,team);
            if(weeks.size()>2){
                LocalDate since=LocalDate.parse(weeks.get(0)).minusWeeks(1);
                var recent=panel.rows(team,since);
                if(recent.stream().anyMatch(r->weeks.get(0).equals(r.get("W")))){
                    result.put("weeks",weeks);
                    result.put("rows",recent);
                    result.put("past",panel.jdbc().queryForList("""
                        select cast(p.w as varchar) w,p.app,p.sid,m.team,
                               coalesce(l.person,p.app||':'||p.sid) person,
                               case when p.app='SALSA' then p.production>=19500 when p.app='OLIVE' then exists(select 1 from p_olive o where o.w=p.w and o.app=p.app and o.sid=p.sid and o.points>=20000) else p.usd>0 end paid
                        from p_pay p
                        left join p_choice c on c.w=p.w and c.app=p.app and c.sid=p.sid
                        left join p_member m on m.w=p.w and m.app=p.app and m.sid=p.sid
                          and (not exists(select 1 from p_member other where other.w=p.w and other.app=p.app
                                and other.sid=p.sid and other.team<>m.team) or c.team=m.team)
                        left join p_link l on l.app=p.app and l.sid=p.sid
                        where p.w<? and (? is null or m.team=?)
                        order by p.w,p.app,p.sid
                        """,since,team,team));
                    if(team==null)result.put("teams",panel.jdbc().queryForList("select team,active from p_team order by team"));
                    return result;
                }
            }
        }
        result.put("rows",panel.rows(team));
        var allowed=team==null?null:panel.currentAccounts(team);
        result.put("notes",team==null?panel.jdbc().queryForList("select * from p_note order by seq desc"):
                panel.jdbc().queryForList("select * from p_note where team=? order by seq desc",team).stream().filter(n->allowed.contains(PanelPages.accountKey(n))).toList());
        if(team==null){
            result.put("repeated",panel.jdbc().queryForList("select cast(w as varchar) cierre,app,sid,team from p_repeated"));
            result.put("teams",panel.jdbc().queryForList("select team,active from p_team order by team"));
            // Solo los conflictos necesitan la lista de candidatas por cuenta.
            result.put("claims",panel.jdbc().queryForList("""
                select distinct cast(w as varchar) as cierre,app,team,
                       case when candidates>1 then sid end as sid
                from (select w,app,sid,team,count(*) over(partition by w,app,sid) candidates from p_member) claims
                """));
        }
        return result;
    }

    public record SheetData(String name,List<List<Object>> rows){}

    @PostMapping("/excel")
    public org.springframework.http.ResponseEntity<byte[]> excel(@RequestBody List<SheetData> sheets,HttpSession session) throws java.io.IOException {
        scope(session);
        check(!sheets.isEmpty() && sheets.size()<=8,"Selección no válida.");
        try(var book=new org.apache.poi.xssf.usermodel.XSSFWorkbook();var stream=new java.io.ByteArrayOutputStream()){
            var heading=book.createCellStyle();
            var font=book.createFont();
            font.setColor(org.apache.poi.ss.usermodel.IndexedColors.WHITE.getIndex());
            font.setBold(true);
            heading.setFont(font);
            heading.setFillForegroundColor(org.apache.poi.ss.usermodel.IndexedColors.DARK_RED.getIndex());
            heading.setFillPattern(org.apache.poi.ss.usermodel.FillPatternType.SOLID_FOREGROUND);
            for(var part:sheets){
                check(part.rows().size()<=20000,"Demasiadas filas. Filtra por equipo.");
                var sheet=book.createSheet(part.name());
                sheet.createFreezePane(0,1);
                int[] widths=new int[24];
                for(var values:part.rows()){
                    check(values.size()<=widths.length,"Demasiadas columnas.");
                    var row=sheet.createRow(sheet.getPhysicalNumberOfRows());
                    for(int i=0;i<values.size();i++){
                        var cell=row.createCell(i);
                        Object value=values.get(i);
                        if(value instanceof Number n)cell.setCellValue(n.doubleValue());
                        else cell.setCellValue(Objects.toString(value,""));
                        if(row.getRowNum()==0)cell.setCellStyle(heading);
                        widths[i]=Math.max(widths[i],Objects.toString(value,"").length()+5);
                    }
                }
                for(int i=0;i<widths.length;i++)if(widths[i]>0)sheet.setColumnWidth(i,Math.min(80,Math.max(14,widths[i]))*256);
            }
            book.write(stream);
            return org.springframework.http.ResponseEntity.ok().header("Cache-Control","no-store")
                .header("Content-Type","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet").body(stream.toByteArray());
        }
    }

    @org.springframework.beans.factory.annotation.Autowired private com.link.comparar.service.Publications publications;
    @GetMapping("/publicaciones")
    public List<Map<String,Object>> publications(HttpSession session,@RequestParam(defaultValue="current") String mode,
            @RequestParam(defaultValue="") String q,@RequestParam(defaultValue="0") int offset){
        if(!admin(session))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return publications.list(mode,q.trim(),Math.max(0,offset));
    }
    @org.springframework.beans.factory.annotation.Autowired
    private com.link.comparar.service.ReviewLog reviewLog;

    @GetMapping("/reviews")
    public Map<String,Object> reviews(HttpSession session,@RequestParam(defaultValue="") String q,
        @RequestParam(defaultValue="") String kind,@RequestParam(defaultValue="1") int page,
        jakarta.servlet.http.HttpServletResponse response){
        if(!admin(session))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        response.setHeader("Cache-Control","private, no-store");
        return reviewLog.list(q.trim(),kind,page);
    }

    @PostMapping("/guardar")
    @Transactional
    public void guardar(@RequestBody Map<String,String> b,HttpSession session) throws GeneralSecurityException {
        String scope=scope(session),op=b.get("op");
        if("undoReview".equals(op)){
            if(scope!=null)throw new ResponseStatusException(HttpStatus.FORBIDDEN);
            reviewLog.undo(Long.parseLong(b.get("seq")));
            return;
        }
        if(op!=null&&Set.of("rejoin","link","unlink","reviewLink","different","resolve").contains(op)){
            if(scope!=null&&!Set.of("reviewLink","different").contains(op))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
            reviewLog.record(b,scope,()->{
                try{applyChange(b,session,scope);}
                catch(GeneralSecurityException e){throw new IllegalStateException(e);}
            });
        }else applyChange(b,session,scope);
    }
    private void applyChange(Map<String,String> b,HttpSession session,String scope) throws GeneralSecurityException {
        String op=b.get("op"),team=b.getOrDefault("team","").trim();
        String app=b.get("app"),sid=b.get("sid");
        if ("password".equals(op) && scope != null) {
            String next = b.getOrDefault("next", "");
            check(next.length() >= 12 && next.length() <= 128 && !next.equals(b.get("current")),
                    "Elige una contraseña distinta de 12 a 128 caracteres.");
            String saved = (String)session.getAttribute("panelVersion");
            byte[] previousSalt = Base64.getDecoder().decode(saved.substring(0, saved.indexOf('.')));
            check(MessageDigest.isEqual(saved.getBytes(), hash(b.getOrDefault("current",""),previousSalt).getBytes()),
                    "Revisa la contraseña actual.");
            byte[] salt = new byte[16];
            new SecureRandom().nextBytes(salt);
            check(panel.jdbc().update("update p_team set secret=? where active and team=? and secret=?",
                    hash(next,salt),scope,saved)==1, "Vuelve a iniciar sesión.");
            session.invalidate();
            return;
        }
        if("joinDate".equals(op)){
            if(scope!=null&&!scope.equals(team))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
            var close=monday(b.get("w"));
            LocalDate date;
            try{date=LocalDate.parse(b.getOrDefault("joined",""));}
            catch(java.time.format.DateTimeParseException ex){throw new IllegalArgumentException("Indica una fecha válida.");}
            check(date.isBefore(close)&&!date.isAfter(LocalDate.now()),"El ingreso debe ser anterior al cierre y no puede estar en el futuro.");
            panel.jdbc().queryForList("select team from p_team where team=? for update",team);
            check(!team.isBlank()&&panel.range(scope,close,close,app,sid).stream().anyMatch(r->
                team.equals(r.get("TEAM"))&&app.equals(r.get("APP"))&&sid.equals(r.get("SID"))&&PanelPages.invalidDate(r)),
                "La cuenta ya se corrigió o no pertenece a este equipo. Actualiza el panel.");
            panel.jdbc().update("merge into p_join_fix key(w,app,sid,team) values(?,?,?,?,?,?)",
                close,app,sid,team,date,scope==null?"Administración":scope);
            return;
        }
        if("note".equals(op)){
            if(scope!=null && !scope.equals(team))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
            String text=b.get("body").trim();
            check(!text.isEmpty() && text.length()<=2000,"Escribe una observación de hasta 2000 caracteres.");
            LocalDate close=monday(b.get("w"));
            check(panel.range(scope,close,close,app,sid).stream().anyMatch(r->team.equals(r.get("TEAM")) && app.equals(r.get("APP"))
                    && sid.equals(r.get("SID")) && b.get("w").equals(r.get("W"))),"Cuenta no disponible para ese equipo.");
            panel.jdbc().update("insert into p_note(team,author,app,sid,body) values(?,?,?,?,?)",team,scope==null?"Administración":scope,app,sid,text);
            return;
        }
        if("reviewLink".equals(op)||"different".equals(op)){
            reviewAccounts(b,scope,"different".equals(op));
            return;
        }
        if(scope!=null)throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        switch(op){
            case "undoPublication","restorePublication" -> publications.change(b.get("rev"),op.equals("restorePublication"));
            case "payment" -> {
                String raw=b.get("paid").trim();
                BigDecimal amount=raw.isBlank()?null:new BigDecimal(raw);
                check(amount==null || (amount.signum()>0 && amount.scale()<=2 && amount.precision()<16),"Indica un pago positivo con hasta dos decimales.");
                check(panel.jdbc().update("update p_pay set usd=? where app='SALSA' and sid=? and w=? and production>=19500",
                        amount,sid,monday(b.get("w")))==1,"No existe un cobro SALSA para ese cierre.");
            }
            case "team" -> {
                check(!"admin".equalsIgnoreCase(team) && team.matches("[\\p{L}0-9 ._-]{1,60}") && b.get("pass").length()>=12,"Indica un nombre y una contraseña de al menos 12 caracteres.");
                byte[] salt=new byte[16];new SecureRandom().nextBytes(salt);
                String secret=hash(b.get("pass"),salt);
                if("reset".equals(b.get("mode"))){
                    check(panel.jdbc().update("update p_team set secret=? where team=?",secret,team)==1,"Tutora inexistente.");
                }else{
                    check(panel.jdbc().queryForList("select team from p_team where lower(team)=lower(?)",team).isEmpty(),"Ya existe esta tutora.");
                    panel.jdbc().update("insert into p_team(team,secret) values(?,?)",team,secret);
                }
            }
            case "active" -> panel.jdbc().update("update p_team set active=not active where team=?",team);
            case "resolve" -> {
                LocalDate w=monday(b.get("w"));
                check(!panel.jdbc().queryForList("select team from p_member where w=? and app=? and sid=? and team=?",w,app,sid,team).isEmpty(),"La tutora no figura en ese corte.");
                check(panel.jdbc().queryForObject("select count(*) from p_member where w=? and app=? and sid=?",Integer.class,w,app,sid)>1,
                    "Esta cuenta ya no tiene un conflicto. Actualiza el cierre.");
                panel.jdbc().update("merge into p_sync key(w,app,sid) values(?,?,?)",w,app,sid);
                panel.jdbc().update("merge into p_choice key(w,app,sid) values(?,?,?,?)",w,app,sid,team);
            }
            case "rejoin" -> {
                String id=b.getOrDefault("otherId","");
                check(id.length()>0 && !id.equals(sid) && app.equals(b.get("otherApp")),
                    "Selecciona dos ID diferentes de la misma aplicación.");
                var db=panel.jdbc();
                db.queryForList("select team from p_team order by team for update");
                String left=identity(app,sid),right=identity(app,id);
                check(left==null || right==null,"Revisa los grupos vinculados antes de unir dos identidades.");
                String person=left!=null?left:right!=null?right:"P:"+UUID.randomUUID();
                String added=left==null?sid:id;
                var accounts=new HashSet<>(db.queryForList("select sid from p_link where person=? and app=?",String.class,person,app));
                accounts.add(left==null?id:sid);
                Set<LocalDate> paidDays=new TreeSet<>();
                for(String existing:accounts){
                    for(var row:panel.range(null,null,null,app,existing))
                        if(PanelPages.paid(row))paidDays.add(LocalDate.parse(row.get("W").toString()));
                }
                for(var row:panel.range(null,null,null,app,added)){
                    if(PanelPages.paid(row)&&paidDays.contains(LocalDate.parse(row.get("W").toString())))
                        throw new IllegalArgumentException("Ambos ID cobraron en el cierre del "+row.get("W")+". Revisa la nómina antes de vincular.");
                }
                for(String existing:accounts){
                    String a=app+":"+existing,z=app+":"+added;
                    check(db.queryForList("select 1 from p_distinct_account where first_key=? and second_key=?",
                        a.compareTo(z)<0?a:z,a.compareTo(z)<0?z:a).isEmpty(),
                        "Se marcaron como personas diferentes. Revisa esa decisión antes de vincular.");
                }
                if(left==null)db.update("insert into p_link(app,sid,person) values(?,?,?)",app,sid,person);
                if(right==null)db.update("insert into p_link(app,sid,person) values(?,?,?)",app,id,person);
            }
            case "link" -> {
                String other=b.getOrDefault("otherApp",""),id=b.getOrDefault("otherId","");
                check(!other.equals(app),"Selecciona cuentas de aplicaciones distintas.");
                // Serializar las confirmaciones para evitar reasignaciones simultáneas.
                panel.jdbc().queryForList("select team from p_team order by team for update");
                String left=identity(app,sid),right=identity(other,id);
                check(left==null || right==null,"Revisa los vínculos actuales antes de unir estas cuentas.");
                String person=left!=null?left:right!=null?right:"P:"+UUID.randomUUID();
                if(left==null)attach(app,sid,person);
                if(right==null)attach(other,id,person);
            }
            case "unlink" -> {
                panel.jdbc().queryForList("select team from p_team order by team for update");
                String person=identity(app,sid);
                check(person!=null && person.equals(b.get("person")),"El vínculo cambió. Actualiza el panel.");
                panel.jdbc().update("delete from p_link where app=? and sid=?",app,sid);
                if(panel.jdbc().queryForObject("select count(*) from p_link where person=?",Integer.class,person)==1)
                    panel.jdbc().update("delete from p_link where person=?",person);
            }
            case "cut" -> panel.corte(monday(b.get("w")),team,sid,b.get("nombre").trim(),
                    new BigDecimal(b.get("total")),new BigDecimal(b.get("rate")),
                    b.get("alta").isBlank()?null:LocalDate.parse(b.get("alta")),
                    b.get("paid").isBlank()?null:new BigDecimal(b.get("paid")));
            default -> throw new IllegalArgumentException("Acción desconocida.");
        }
    }
    private void reviewAccounts(Map<String,String> body,String scope,boolean different){
        var db=panel.jdbc();
        LocalDate close=monday(body.get("w"));
        var keys=new LinkedHashSet<String>();
        // Also accept a pair from an older panel.
        if(body.containsKey("count")){
            int count;
            try{count=Integer.parseInt(body.get("count"));}
            catch(NumberFormatException ex){throw new IllegalArgumentException("Selección incorrecta.");}
            check(count>=2&&count<=(different?50:4),"Revisa la cantidad de cuentas.");
            for(int i=0;i<count;i++)keys.add(body.get("app"+i)+":"+body.get("sid"+i));
            check(keys.size()==count,"Hay cuentas repetidas.");
        }else{
            keys.add(body.get("app")+":"+body.get("sid"));
            keys.add(body.get("otherApp")+":"+body.get("otherId"));
        }
        db.queryForList("select team from p_team order by team for update");
        var rows=panel.range(scope,close,close,null,null).stream()
            .filter(r->keys.contains(PanelPages.accountKey(r))).toList();
        check(rows.size()==keys.size()&&rows.size()>=2,"Actualiza el panel y revisa el equipo de cada cuenta.");
        var apps=new HashSet<String>();
        var ids=new HashSet<String>();
        var phones=new HashSet<String>();
        var persons=new LinkedHashSet<String>();
        var groups=new LinkedHashSet<String>();
        for(var r:rows){
            String app=r.get("APP").toString(),sid=r.get("SID").toString();
            apps.add(app);
            ids.add(sid);
            phones.add(Objects.toString(r.get("PHONE"),"").replaceAll("[^0-9]",""));
            persons.add(r.get("PERSON").toString());
            String group=identity(app,sid);
            if(group!=null)groups.add(group);
            if(scope!=null)check(db.queryForList("select 1 from p_member where team<>? and app=? and sid=?",scope,app,sid).isEmpty(),
                "Pide a administración que revise las cuentas con otros equipos.");
        }
        boolean salsaReview=different&&apps.equals(Set.of("SALSA"))&&rows.stream().allMatch(PanelPages::paid);
        check((apps.size()>1||salsaReview||different&&scope==null)&&(ids.size()==1||phones.size()==1&&phones.iterator().next().length()>=9),
            "Verifica que las cuentas compartan un teléfono o ID entre aplicaciones.");
        for(String group:groups){
            if(scope!=null)check(db.queryForList("""
                select 1 from p_link l where person=? and
                (not exists(select 1 from p_member m where m.app=l.app and m.sid=l.sid and team=? and w=?)
                or exists(select 1 from p_member m where m.app=l.app and m.sid=l.sid and team<>?))
                """,group,scope,close,scope).isEmpty(),"Administración debe revisar el resto de las cuentas vinculadas.");
        }
        check(persons.size()>1,"Estas cuentas ya están vinculadas.");
        if(different){
            check(persons.size()==rows.size(),"Selecciona solo una cuenta por persona ya vinculada.");
            for(String a:keys)for(String b:keys)if(a.compareTo(b)<0)
                db.update("merge into p_distinct_account key(first_key,second_key) values(?,?,?)",a,b,scope==null?"Administración":scope);
            return;
        }
        check(apps.size()==rows.size(),"Selecciona solo una cuenta por aplicación.");
        var members=new HashSet<>(keys);
        for(String group:groups)members.addAll(db.queryForList("select app||':'||sid from p_link where person=?",String.class,group));
        // Existing ID changes within one group are valid. Do not create new ones via cross-app links.
        var owners=new HashMap<String,String>();
        for(String member:members){
            String[] parts=member.split(":",2);
            String owner=Objects.toString(identity(parts[0],parts[1]),member);
            String previous=owners.putIfAbsent(parts[0],owner);
            check(previous==null||previous.equals(owner),"Un vínculo existente ya incluye una cuenta de esa aplicación.");
        }
        String person=groups.isEmpty()?"P:"+UUID.randomUUID():groups.iterator().next();
        for(String group:groups)if(!group.equals(person))db.update("update p_link set person=? where person=?",person,group);
        for(var r:rows)if(!groups.contains(r.get("PERSON")))attach((String)r.get("APP"),(String)r.get("SID"),person);
        for(String a:members)for(String b:members)if(a.compareTo(b)<0)
            db.update("delete from p_distinct_account where first_key=? and second_key=?",a,b);
    }
    private String identity(String app,String id){
        check(!panel.jdbc().queryForList("""
                select 1 from p_member where app=? and sid=?
                union all select 1 from p_pay where app=? and sid=?
                """,app,id,app,id).isEmpty(),"Cuenta no disponible.");
        return panel.jdbc().queryForList("select person from p_link where app=? and sid=?",String.class,app,id)
                .stream().findFirst().orElse(null);
    }
    private void attach(String app,String id,String person){
        check(panel.jdbc().queryForList("select sid from p_link where person=? and app=?",person,app).isEmpty(),
                "Esta persona ya tiene una cuenta de esa aplicación. Revisa el vínculo.");
        panel.jdbc().update("insert into p_link(app,sid,person) values(?,?,?)",app,id,person);
    }
    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String,String> error(IllegalArgumentException ex){return Map.of("error",ex.getMessage());}
}
