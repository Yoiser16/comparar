package com.link.comparar.controller;

import com.link.comparar.service.PanelService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.*;
import static com.link.comparar.controller.PanelPages.*;

final class WeeklyPage {
    private final PanelService service;
    private final String scope,team,app;
    private final LocalDate day;
    WeeklyPage(PanelService service,String scope,String team,String app,LocalDate day){
        this.service=service;this.scope=scope;this.team=team;this.app=app;this.day=day;
    }
    record Detail(Map<String,Object> r,Map<String,Object> a,Map<String,Object> b,String state,
                  BigDecimal delta,BigDecimal percent,BigDecimal previousPay,BigDecimal currentPay,BigDecimal payDelta,String reason,boolean fresh,boolean appEntry,boolean converted,String activity,boolean twoWeeks,boolean stoppedHere){
        boolean accepts(String filter, String q){
            if(!matches(r,q))return false;
            return switch(filter){
                case "" -> !state.equals("Sin registro")||twoWeeks||!q.isEmpty();
                case "Activas sin cobro" -> activeUnpaid(b);
                case "Cobró más en Salsa" -> payDelta!=null && payDelta.signum()>0;
                case "Cobró menos en Salsa" -> payDelta!=null && payDelta.signum()<0;
                case "Mejoró" -> delta!=null && delta.signum()>0;
                case "Disminuyó" -> delta!=null && delta.signum()<0;
                case "Igual" -> delta!=null && delta.signum()==0;
                case "Fechas por revisar" -> b!=null && PanelPages.invalidDate(b);
                case "Importes pendientes" -> PanelPages.pendingAmount(b);
                case "Todas" -> true;
                case "Cobraron" -> paid(b);
                case "Dos semanas sin cobrar" -> twoWeeks;
                case "Cobró en otra aplicación" -> stoppedHere;
                case "Reintegros" -> state.startsWith("Reintegro ");
                case "Ingresos por aplicación" -> appEntry;
                case "Nuevas" -> fresh;
                case "Nuevas con cobro" -> fresh&&converted;
                case "Nuevas sin cobro" -> fresh&&!converted;
                default -> state.equals(filter);
            };
        }
        List<?> columns(){
            return Arrays.asList(r.get("NOMBRE"),r.get("TEAM"),r.get("APP"),state,value(a),value(b),delta,
                "SALSA".equals(r.get("APP"))?"monedas":"USD",b==null?null:b.get("USD"),b==null?null:b.get("COMISION"),previousPay,currentPay,payDelta);
        }
    }
    // Only an observed Salsa result below the minimum is a known zero.
    private static BigDecimal salsaPay(Map<String,Object> row){
        if(row==null || !"SALSA".equals(row.get("APP")) || row.get("PRODUCTION")==null)return null;
        return paid(row)?number(row,"USD"):BigDecimal.ZERO;
    }
    static boolean activeUnpaid(Map<String,Object> row){
        return row!=null && "SALSA".equals(row.get("APP")) && !paid(row)
                && value(row)!=null && value(row).signum()>0;
    }
    static BigDecimal percent(BigDecimal previous, BigDecimal delta){
        if(delta==null || previous==null || previous.signum()==0)return null;
        return delta.movePointRight(2).divide(previous,2,java.math.RoundingMode.HALF_UP);
    }
    private static Set<String> people(List<Map<String,Object>> rows){
        return rows.stream().filter(PanelPages::paid).map(r->str(r,"PERSON")).collect(Collectors.toSet());
    }
    private static BigDecimal sum(List<Map<String,Object>> rows,String field){
        return rows.stream().map(r->number(r,field)).filter(Objects::nonNull).reduce(BigDecimal.ZERO,BigDecimal::add);
    }
    private static Map<String,Map<String,Object>> index(List<Map<String,Object>> rows){
        var result=new LinkedHashMap<String,Map<String,Object>>();
        rows.forEach(r->result.put(key(r),r));
        return result;
    }
    private List<String> gaps(LocalDate w,List<Map<String,Object>> loads,List<String> active){
        var platforms=loads.stream().filter(c->w.equals(c.get("W"))||w.minusWeeks(1).equals(c.get("W")))
            .map(c->str(c,"APP")).collect(Collectors.toCollection(TreeSet::new));
        if(!app.isEmpty())platforms.add(app);
        var gaps=new ArrayList<String>();
        for(String platform:platforms){
            Set<String> actual=new HashSet<>(),expected=new TreeSet<>();
            for(var c:loads)if(str(c,"APP").equals(platform)){
                if(w.equals(c.get("W")))actual.add(str(c,"TEAM"));
                if(w.minusWeeks(1).equals(c.get("W")))expected.add(str(c,"TEAM"));
            }
            if(actual.isEmpty()){gaps.add(platform+" · falta el corte");continue;}
            if(!platform.equals("SUPERLIVE"))expected.addAll(active);
            expected.removeAll(actual);
            if(!expected.isEmpty())gaps.add(platform+" · "+String.join(", ",expected));
        }
        return gaps;
    }

    List<Detail> build(Map<String,Object> out,List<Map<String,Object>> rows){
        return build(out,rows,rows);
    }

    List<Detail> build(Map<String,Object> out,List<Map<String,Object>> rows,List<Map<String,Object>> visible){
        String previous=day.minusWeeks(1).toString();
        var before=rows.stream().filter(r->str(r,"W").equals(previous)).toList();
        var now=rows.stream().filter(r->str(r,"W").equals(day.toString())).toList();
        var prev=index(before);
        var current=index(now);
        var groups=List.of("SALSA","LIVEJOY","OLIVE","SUPERLIVE").stream()
                .filter(g->rows.stream().anyMatch(r->str(r,"APP").equals(g))).toList();
        Set<String> comparable=groups.stream().filter(g->before.stream().anyMatch(r->g.equals(r.get("APP")))
            &&now.stream().anyMatch(r->g.equals(r.get("APP")))).collect(Collectors.toSet());
        var db=service.jdbc();
        List<String> active=team.isEmpty()?db.queryForList("select team from p_team where active",String.class):List.of();
        var loads=db.queryForList("""
            select distinct w,app,team from p_member where w between ? and ?
              and (?='' or team=?) and (?='' or app=?)
            """,day.minusWeeks(5),day,team,team,app,app);
        loads.forEach(r->r.put("W",LocalDate.parse(str(r,"W"))));
        var missing=gaps(day,loads,active);
        var prior=gaps(day.minusWeeks(1),loads,active);
        boolean ready=!groups.isEmpty()&&comparable.size()==groups.size()&&missing.isEmpty()&&prior.isEmpty();
        // General activity uses confirmed identities across apps, within the authenticated scope.
        var generalNow=new HashSet<String>();
        var generalPrior=new HashSet<String>();
        var priorRoster=new HashSet<String>();
        var slow=new HashSet<String>();
        var uncertain=new HashSet<String>();
        for(var row:visible){
            String person=str(row,"PERSON");
            boolean today=day.toString().equals(row.get("W"));
            if(paid(row))(today?generalNow:generalPrior).add(person);
            if(!today&&row.get("TEAM")!=null)priorRoster.add(person);
            if(today&&(activeUnpaid(row)||(!paid(row)&&number(row,"POINTS")!=null&&number(row,"POINTS").signum()>0)))slow.add(person);
            if(PanelPages.pendingAmount(row)||row.get("TEAM")==null)uncertain.add(person);
        }
        var globalLoads=db.queryForList("""
            select distinct w,app,team from p_member where w between ? and ? and (? is null or team=?)
            """,day.minusWeeks(2),day,scope,scope);
        globalLoads.forEach(r->r.put("W",LocalDate.parse(str(r,"W"))));
        var expected=scope==null?db.queryForList("select team from p_team where active",String.class):List.of(scope);
        var overall=new WeeklyPage(service,scope,scope==null?"":scope,"",day);
        boolean complete=overall.gaps(day,globalLoads,expected).isEmpty();
        boolean bothComplete=complete&&overall.gaps(day.minusWeeks(1),globalLoads,expected).isEmpty();
        var paidApps=new HashSet<String>();
        var simultaneous=new HashSet<String>();
        for(var row:now)if(paid(row)){
            String key=str(row,"APP")+":"+str(row,"PERSON");
            if(!paidApps.add(key))simultaneous.add(key);
        }
        var payers=people(now);
        var last=people(before);
        var known=rows.stream().filter(r->r.get("JOINED")!=null&&str(r,"JOINED").compareTo(previous)<0
            ||str(r,"W").equals(previous)&&paid(r)).map(r->str(r,"PERSON")).collect(Collectors.toSet());
        // A roster or payment predating this week counts even outside the selected app.
        var existingAccounts=new HashSet<String>();
        var knownApps=new HashSet<String>();
        db.query("""
            select distinct m.app,m.sid,coalesce(l.person,m.app||':'||m.sid)
            from p_member m left join p_link l on l.app=m.app and l.sid=m.sid
            where (m.w<? and (m.joined is null or m.joined<m.w)) or (m.w=? and m.joined<?)
            """,rs->{
                existingAccounts.add(rs.getString(1)+":"+rs.getString(2));
                known.add(rs.getString(3));
                knownApps.add(rs.getString(1)+":"+rs.getString(3));
            },day,day,day.minusWeeks(1));
        var historical=new HashSet<String>();
        var trends=new TreeMap<String,Set<String>>();
        // Only payment keys are needed for returning users and the six-week chart.
        // Agency-wide totals do not depend on team membership. Avoid resolving each
        // historical account against the roster when the filter includes every team.
        String historySql=team.isEmpty()?"""
            select p.w,p.app,p.sid,null as team,coalesce(l.person,p.app||':'||p.sid) person
            from p_pay p
            left join p_link l on l.app=p.app and l.sid=p.sid
            where p.w<?
              and case when p.app='SALSA' then p.production>=19500 when p.app='OLIVE' then exists(select 1 from p_olive o where o.w=p.w and o.app=p.app and o.sid=p.sid and o.points>=20000) else p.usd>0 end
            """:"""
            select p.w,p.app,p.sid,m.team,coalesce(l.person,p.app||':'||p.sid) person
            from p_pay p
            left join p_choice c on c.w=p.w and c.app=p.app and c.sid=p.sid
            left join p_member m on m.w=p.w and m.app=p.app and m.sid=p.sid
                and (c.team=m.team or not exists(select 1 from p_member t where t.w=p.w and t.app=p.app and t.sid=p.sid and t.team<>m.team))
            left join p_link l on l.app=p.app and l.sid=p.sid
            where p.w<? and (? is null or m.team=?)
              and case when p.app='SALSA' then p.production>=19500 when p.app='OLIVE' then exists(select 1 from p_olive o where o.w=p.w and o.app=p.app and o.sid=p.sid and o.points>=20000) else p.usd>0 end
            """;
        var earliest=day.minusWeeks(5);
        db.query(historySql,rs->{
                // Los pagos previos de una identidad vinculada impiden contarla como alta otra vez.
                known.add(rs.getString(5));
                knownApps.add(rs.getString(2)+":"+rs.getString(5));
                existingAccounts.add(rs.getString(2)+":"+rs.getString(3));
                if(!app.isEmpty()&&!app.equals(rs.getString(2)))return;
                historical.add(rs.getString(2)+":"+rs.getString(3));
                LocalDate w=rs.getDate(1).toLocalDate();
                if(!w.isBefore(earliest)&&(team.isEmpty()||team.equals(rs.getString(4))))
                    trends.computeIfAbsent(w.toString(),k->new HashSet<>()).add(rs.getString(5));
            },team.isEmpty()?new Object[]{day}:new Object[]{day,scope,scope});
        trends.put(day.toString(),payers);
        var chart=new ArrayList<List<?>>();
        for(int i=5;i>=0;i--){
            var w=day.minusWeeks(i);
            var n=trends.get(w.toString());
            boolean loaded=i==0?!now.isEmpty():i==1?!before.isEmpty():loads.stream().anyMatch(r->w.equals(r.get("W")));
            Integer count=n==null?Integer.valueOf(0):Integer.valueOf(n.size());
            chart.add(Arrays.asList(w.toString(),!loaded&&count==0?null:count));
        }
        var all=new LinkedHashMap<>(current);
        prev.forEach((k,r)->{if(paid(r)&&comparable.contains(str(r,"APP")))all.putIfAbsent(k,r);});
        List<Detail> details=new ArrayList<>();
        for(var entry:all.entrySet()){
            String k=entry.getKey();
            var r=entry.getValue();
            var a=prev.get(k);var b=current.get(k);
            boolean live="SUPERLIVE".equals(r.get("APP")),can=comparable.contains(r.get("APP"));
            boolean appEntry=b!=null&&str(b,"JOINED").compareTo(previous)>=0&&str(b,"JOINED").compareTo(day.toString())<0&&!existingAccounts.contains(b.get("APP")+":"+b.get("SID"));
            boolean rejoined=appEntry&&knownApps.contains(b.get("APP")+":"+b.get("PERSON"));
            if(rejoined)appEntry=false;
            boolean fresh=appEntry&&!known.contains(b.get("PERSON"));
            BigDecimal old=value(a),currentValue=value(b);
            String reason=!can?"Comparación pendiente":old==null?"Sin registro anterior":
                    currentValue==null?"Sin registro actual":null;
            if(can && live && (old==null || currentValue==null))reason="Falta corte o pago confirmado";
            BigDecimal delta=reason==null?currentValue.subtract(old):null;
            String state=paid(b)?"Cobró":b==null||b.get("PRODUCTION")==null?"Sin registro":
                (live||"OLIVE".equals(r.get("APP")))&&b.get("USD")==null?"Pago por confirmar":activeUnpaid(b)?"Activa sin cobro":
                "SALSA".equals(r.get("APP"))&&currentValue.signum()==0?"Sin actividad":"Sin cobro";
            if(b==null&&live)state="Falta el corte";
            else if(can&&paid(a)&&!paid(b)&&!state.equals("Pago por confirmar"))
                state=!ready?"Revisar cierre":payers.contains(r.get("PERSON"))?"Cobró en otra cuenta":"Dejó de cobrar";
            else if(paid(b)&&!historical.contains(k))state="Primer cobro observado";
            else if(can&&paid(b)&&!paid(a)&&!(live&&(a==null||a.get("USD")==null)))state="Volvió a cobrar";
            String person=str(r,"PERSON");
            boolean isActive=generalNow.contains(person);
            boolean twoWeeks=bothComplete&&priorRoster.contains(person)&&b!=null&&b.get("TEAM")!=null
                &&!isActive&&!generalPrior.contains(person)&&!uncertain.contains(person);
            String activity=isActive?"Activa":!complete||uncertain.contains(person)?"Por confirmar":
                slow.contains(person)?"Actividad intermitente":"Sin cobro registrado";
            boolean stoppedHere=isActive&&!paid(b)&&paid(a)&&can&&ready&&!PanelPages.pendingAmount(b);
            if(stoppedHere&&paidApps.contains(r.get("APP")+":"+person)){
                stoppedHere=false;
                state="Cobró con otro ID";
            }
            if(stoppedHere)state="Dejó de cobrar aquí";
            if(rejoined)state=paid(b)?"Reintegro con cobro":"Reintegro sin cobro";
            if(paid(b)&&simultaneous.contains(r.get("APP")+":"+person))state="Revisar cobros simultáneos";
            BigDecimal from=salsaPay(a),to=salsaPay(b);
            BigDecimal payDelta=reason==null&&from!=null&&to!=null?to.subtract(from):null;
            details.add(new Detail(r,a,b,state,delta,percent(old,delta),from,to,payDelta,reason,fresh,appEntry,payers.contains(r.get("PERSON")),
                activity,twoWeeks,stoppedHere));
        }
        var counts=new LinkedHashMap<String,Long>();
        var filters=new LinkedHashSet<>(List.of("Cobraron","Nuevas","Nuevas con cobro","Nuevas sin cobro","Dejó de cobrar","Mejoró","Disminuyó"));
        if(groups.contains("SALSA")){
            filters.addAll(List.of("Activas sin cobro","Cobró más en Salsa","Cobró menos en Salsa"));
            out.put("salsaChecks",PanelPages.salsaChecks(service,now).size());
        }
        filters.add("Dos semanas sin cobrar");
        filters.add("Cobró en otra aplicación");
        filters.add("Fechas por revisar");
        filters.add("Importes pendientes");
        details.forEach(d->{if(!d.state.equals("Activa sin cobro")&&!d.state.equals("Cobró"))filters.add(d.state);});
        filters.add("Reintegros");
        if(!simultaneous.isEmpty())filters.add("Revisar cobros simultáneos");
        filters.forEach(f->counts.put(f,details.stream().filter(d->d.accepts(f,"")).map(d->d.r.get("PERSON")).distinct().count()));
        counts.put("Ingresos por aplicación",details.stream().filter(Detail::appEntry).count());
        out.put("idChecks",PanelPages.coincidences(service,now,true).size());
        out.put("counts",counts);out.put("ready",ready);out.put("missing",missing);out.put("prior",prior);
        out.put("hasRows",!now.isEmpty());out.put("trend",chart);out.put("previous",last.size());
        out.put("retained",payers.stream().filter(last::contains).count());
        out.put("accounts",now.stream().filter(PanelPages::paid).count());
        out.put("noAmount",now.stream().filter(r->paid(r)&&r.get("USD")==null).count());
        out.put("noDate",now.stream().filter(PanelPages::invalidDate).count());
        out.put("reportedCount",now.stream().filter(r->paid(r)&&r.get("USD")!=null&&!Boolean.TRUE.equals(r.get("SALSA_CALCULATED"))&&!"OLIVE".equals(r.get("APP"))).count());
        out.put("pendingAmounts",now.stream().filter(PanelPages::pendingAmount).count());
        out.put("salsaCalculated",sum(now.stream().filter(r->Boolean.TRUE.equals(r.get("SALSA_CALCULATED"))).toList(),"USD"));
        out.put("calculated",sum(now.stream().filter(r->paid(r)&&"OLIVE".equals(r.get("APP"))).toList(),"USD"));
        out.put("reported",sum(now.stream().filter(r->paid(r)&&!Boolean.TRUE.equals(r.get("SALSA_CALCULATED"))&&!"OLIVE".equals(r.get("APP"))).toList(),"USD"));
        if(scope==null)out.put("returnChecks",PanelPages.returns(service,now).size());
        out.put("identityChecks",PanelPages.coincidences(service,now,false).size());
        out.put("unassigned",now.stream().filter(r->paid(r)&&r.get("TEAM")==null).count());
        out.put("commission",sum(now,"COMISION"));
        out.put("income",sum(now.stream().filter(PanelPages::paid).toList(),"USD"));
        if(scope==null)out.put("agency",sum(now,"AGENCY"));
        var summary=new ArrayList<List<?>>();
        for(String g:groups){
            var x=before.stream().filter(r->g.equals(r.get("APP"))).toList();
            var y=now.stream().filter(r->g.equals(r.get("APP"))).toList();
            var fresh=details.stream().filter(d->d.appEntry&&g.equals(d.r.get("APP"))).toList();
            var xp=x.stream().filter(PanelPages::paid).toList();
            var yp=y.stream().filter(PanelPages::paid).toList();
            boolean salsa=g.equals("SALSA"),can=comparable.contains(g);
            String field=salsa?"PRODUCTION":"USD";
            if(salsa && !y.isEmpty()){
                BigDecimal total=sum(y,field),withPayment=sum(yp,field);
                out.put("salsa",Map.of("total",total,"paid",withPayment,"unpaid",total.subtract(withPayment),
                        "reported",y.stream().filter(row->value(row)!=null).count()));
            }
            summary.add(Arrays.asList(g,x.isEmpty()?null:xp.size(),y.isEmpty()?null:yp.size(),can?yp.size()-xp.size():null,
                fresh.size(),fresh.stream().filter(d->paid(d.b)).count(),y.isEmpty()?null:sum(yp,field),can?sum(yp,field).subtract(sum(xp,field)):null,
                salsa?"monedas":"USD",y.stream().anyMatch(r->r.containsKey("COMISION"))?sum(y,"COMISION"):g.equals("SUPERLIVE")?"Por definir":"Sin liquidar"));
        }
        out.put("summary",summary);
        var teams=new ArrayList<List<?>>();
        if(scope==null&&team.isEmpty()){
            for(String t:db.queryForList("select team from p_team order by team",String.class)){
                var a=people(before.stream().filter(r->t.equals(r.get("TEAM"))).toList());
                var b=now.stream().filter(r->t.equals(r.get("TEAM"))).toList();
                var set=people(b);
                teams.add(Arrays.asList(t,a.size(),b.isEmpty()?null:set.size(),set.stream().filter(a::contains).count(),
                    b.stream().anyMatch(r->r.containsKey("COMISION"))?sum(b,"COMISION"):null));
            }
        }
        out.put("teams",teams);
        out.put("superlive",now.stream().filter(r->"SUPERLIVE".equals(r.get("APP"))).toList());
        return details;
    }
}
