package com.link.comparar.controller;

import com.link.comparar.service.PanelService;
import jakarta.servlet.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.function.*;
import java.util.stream.*;
import static com.link.comparar.service.PanelService.*;

@RestController
@RequestMapping("/panel/api")
public class PanelPages implements WebMvcConfigurer {
    private final PanelController access;
    private final PanelService service;
    public PanelPages(PanelController access, PanelService service){
        this.access=access;
        this.service=service;
    }

    // Keep only bounded, short-lived windows. Never cache session permissions.
    private record Window(String team, LocalDate from, LocalDate to, String app, String id){}
    private record Cached(long expires,List<Map<String,Object>> rows){}
    private final Map<Window,Cached> cache=new LinkedHashMap<>();
    private record WeeklyKey(String scope,String team,String app,LocalDate day){}
    private record Snapshot(long expires,Map<String,Object> summary,List<WeeklyPage.Detail> details){}
    private final Map<WeeklyKey,Snapshot> summaries=new LinkedHashMap<>();
    private long revision;
    synchronized void invalidate(){revision++;cache.clear();summaries.clear();}
    @Override public void addInterceptors(InterceptorRegistry registry){
        registry.addInterceptor(new HandlerInterceptor(){
            @Override public void afterCompletion(HttpServletRequest req,HttpServletResponse res,Object handler,Exception failure){
                if(!"GET".equals(req.getMethod()) && !req.getRequestURI().endsWith("/panel/api/excel"))invalidate();
            }
        });
    }
    private List<Map<String,Object>> load(Window w){
        long version;
        synchronized(this){
            version=revision;
            Cached hit=cache.get(w);
            if(hit!=null&&hit.expires>System.nanoTime())return hit.rows;
        }
        var result=service.range(w.team,w.from,w.to,w.app,w.id);
        synchronized(this){
            if(version==revision&&result.size()<=12000){
                if(cache.size()>=5)cache.remove(cache.keySet().iterator().next());
                cache.put(w,new Cached(System.nanoTime()+30_000_000_000L,result));
            }
        }
        return result;
    }

    private List<Map<String,Object>> coverage(String team){
        return service.jdbc().queryForList("""
            select distinct cast(w as varchar) cierre,app,team from p_member
            where (? is null or team=?) order by cierre desc
            """,team,team);
    }
    @GetMapping("/info")
    public Map<String,Object> info(HttpSession session){
        String scope=access.scope(session);
        Map<String,Object> info=new HashMap<>();
        info.put("admin",scope==null);
        info.put("team",scope);
        var loads=coverage(scope);
        info.put("coverage",loads);
        var weeks=new TreeSet<String>(Comparator.reverseOrder());
        loads.forEach(m->weeks.add(str(m,"CIERRE")));
        if(scope==null){
            weeks.addAll(service.jdbc().queryForList("select distinct cast(w as varchar) from p_pay",String.class));
            info.put("teams",service.jdbc().queryForList("select team,active from p_team order by team"));
        }
        info.put("weeks",weeks);
        return info;
    }

    static String str(Map<String,Object> r,String k){return r==null?"":Objects.toString(r.get(k),"");}
    static String key(Map<String,Object> r){return str(r,"APP")+":"+str(r,"SID");}
    static boolean paid(Map<String,Object> r){return r!=null&&Boolean.TRUE.equals(r.get("PAID"));}
    static BigDecimal number(Map<String,Object> r,String k){return r==null||r.get(k)==null?null:new BigDecimal(str(r,k));}
    static BigDecimal value(Map<String,Object> r){return number(r,"SALSA".equals(str(r,"APP"))?"PRODUCTION":"USD");}
    static String fold(String s){
        return java.text.Normalizer.normalize(s,java.text.Normalizer.Form.NFD).replaceAll("\\p{M}","").toLowerCase(Locale.ROOT).trim();
    }
    static boolean matches(Map<String,Object> r,String q){
        return q.isEmpty()||fold(str(r,"NOMBRE")+" "+str(r,"SID")).contains(q);
    }
    private static int intParam(Map<String,String> q,String name,int fallback){
        try{return Integer.parseInt(q.get(name));}catch(NumberFormatException ignored){return fallback;}
    }
    private static int compare(Object a,Object b){
        if(a==b)return 0;
        if(a==null||b==null)return a==null?1:-1;
        if(a instanceof Number&&b instanceof Number)return new BigDecimal(a.toString()).compareTo(new BigDecimal(b.toString()));
        return fold(a.toString()).compareTo(fold(b.toString()));
    }
    static <T> void page(Map<String,Object> result,Map<String,String> args,List<T> source,Function<T,List<?>> columns){
        int size=intParam(args,"size",25);
        check(Set.of(10,15,25,50,100).contains(size),"Tamaño de página no válido.");
        int sort=intParam(args,"sort",-1);
        if(sort>=0&&!source.isEmpty()){
            check(sort<columns.apply(source.get(0)).size(),"Columna desconocida.");
            boolean reverse="desc".equals(args.get("dir"));
            var keys=new IdentityHashMap<T,Object>();
            source.forEach(x->keys.put(x,columns.apply(x).get(sort)));
            source=new ArrayList<>(source);
            source.sort((a,b)->{
                Object x=keys.get(a),y=keys.get(b);
                return reverse&&x!=null&&y!=null?compare(y,x):compare(x,y);
            });
        }
        int total=source.size(),pages=Math.max(1,(total+size-1)/size);
        int index=Math.min(pages,Math.max(1,intParam(args,"page",1)));
        int first=(index-1)*size;
        result.put("page",index);
        result.put("pages",pages);
        result.put("total",total);
        result.put("size",size);
        result.put("items",source.subList(first,Math.min(first+size,total)));
        if("true".equals(args.get("export")))result.put("selection",source);
    }
    @GetMapping("/pagina")
    public Map<String,Object> list(@RequestParam Map<String,String> args,HttpSession session,HttpServletResponse response){
        response.setHeader("Cache-Control","private, no-store");
        String scope=access.scope(session);
        String kind=args.getOrDefault("view","week");
        String team=scope==null?args.getOrDefault("team",""):scope;
        String app=args.getOrDefault("app",""),q=fold(args.getOrDefault("q",""));
        if(scope!=null&&Set.of("reviewReturns","suggest","issues","dates","amounts","super").contains(kind))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var result=new HashMap<String,Object>();
        if(kind.equals("notes")||kind.equals("search")){
            notes(result,args,team,app,q,kind,scope);
            return result;
        }
        if(kind.equals("profile")||kind.equals("super")){
            String id=kind.equals("profile")?args.get("id"):null;
            check(id==null?kind.equals("super"):!id.isBlank()&&!app.isBlank(),"Indica la cuenta.");
            var history=load(new Window(scope,null,null,id==null?"SUPERLIVE":app,id));
            var selected=new ArrayList<>(history);
            if(id!=null)selected.removeIf(r->!str(r,"TEAM").equals(team));
            else selected.removeIf(r->(!team.isEmpty()&&!team.equals(str(r,"TEAM")))||!matches(r,q));
            Collections.reverse(selected);
            page(result,args,selected,r->id==null?Arrays.asList(r.get("W"),r.get("NOMBRE"),r.get("TEAM"),r.get("PRODUCTION"),r.get("PRIOR"),r.get("RATE"),r.get("USD")):
                Arrays.asList(r.get("W"),r.get("PAID"),value(r),r.get("USD"),r.get("COMISION")));
            if(id!=null){
                check(!selected.isEmpty(),"Cuenta no disponible.");
                var linked=new ArrayList<Map<String,Object>>();
                var ids=new LinkedHashSet<String>();
                ids.add(id);
                var paidClosings=new TreeSet<LocalDate>();
                var anchor=selected.get(0);
                String person=str(anchor,"PERSON");
                if(person.startsWith("P:")){
                    LocalDate close=args.containsKey("close")?monday(args.get("close")):LocalDate.parse(str(anchor,"W"));
                    for(var acc:service.jdbc().queryForList("select app,sid from p_link where person=? order by app",person)){
                        String platform=str(acc,"APP"),sid=str(acc,"SID");
                        var accounts=load(new Window(scope,null,close,platform,sid));
                        if(!accounts.isEmpty()){
                            var latest=accounts.get(accounts.size()-1);
                            if(!person.equals(latest.get("PERSON")))continue;
                            linked.add(latest);
                            if(platform.equals(app)){
                                ids.add(sid);
                                for(var row:accounts)
                                    if(paid(row))paidClosings.add(LocalDate.parse(str(row,"W")));
                            }
                        }
                    }
                    if(ids.size()>1){
                        int consecutive=0;
                        while(paidClosings.contains(close.minusWeeks(consecutive)))consecutive++;
                        result.put("continuity",Map.of("through",close.toString(),"weeks",consecutive,"ids",ids.size()));
                    }
                }
                result.put("linked",linked);
                result.put("chart",selected.stream().map(r->Arrays.asList(r.get("W"),r.get("PAID"),value(r))).toList());
                // Keep notes scoped to the selected team, including after an ID change.
                var params=new ArrayList<Object>(List.of(app,team));
                params.addAll(ids);
                String where=" from p_note where app=? and team=? and sid in ("+String.join(",",Collections.nCopies(ids.size(),"?"))+")";
                result.put("commentCount",service.jdbc().queryForObject("select count(*)"+where,Integer.class,params.toArray()));
                params.add(Math.max(0,intParam(args,"notePage",1)-1)*15L);
                result.put("comments",service.jdbc().queryForList("select *"+where+" order by seq desc limit 15 offset ?",params.toArray()));
            }
            return result;
        }
        LocalDate day=monday(args.get("week"));
        LocalDate start=kind.equals("week")?day.minusWeeks(1):day;
        if(kind.equals("week")){
            WeeklyKey key=new WeeklyKey(scope,team,app,day);
            Snapshot snap;
            long version;
            synchronized(this){snap=summaries.get(key);version=revision;}
            if(snap==null||snap.expires<=System.nanoTime()){
                var visible=load(new Window(scope,start,day,null,null));
                var rows=visible.stream().filter(r->(team.isEmpty()||str(r,"TEAM").equals(team))&&(app.isEmpty()||str(r,"APP").equals(app))).toList();
                var summary=new HashMap<String,Object>();
                var details=new WeeklyPage(service,scope,team,app,day).build(summary,rows,visible);
                snap=new Snapshot(System.nanoTime()+20_000_000_000L,summary,details);
                synchronized(this){
                    if(version==revision&&details.size()<=12000){
                        if(summaries.size()>=4)summaries.remove(summaries.keySet().iterator().next());
                        summaries.put(key,snap);
                    }
                }
            }
            result.putAll(snap.summary);
            var selected=snap.details.stream().filter(d->d.accepts(args.getOrDefault("filter",""),q)).toList();
            page(result,args,selected,WeeklyPage.Detail::columns);
            if("true".equals(args.get("export")))result.put("details",snap.details);
            return result;
        }
        if(kind.equals("month")){
            // Thursday determines which month contains most of the Monday-Sunday week.
            var month=java.time.YearMonth.from(day.minusDays(4));
            var first=month.atDay(1).with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.THURSDAY)).plusDays(4);
            int length=month.equals(java.time.YearMonth.from(first.plusWeeks(4).minusDays(4)))?5:4;
            var end=first.plusWeeks(length-1);
            var entries=load(new Window(null,first,end,null,null));
            if(scope!=null){
                var allowed=service.currentAccounts(scope);
                entries=entries.stream().filter(r->allowed.contains(accountKey(r))).toList();
            }
            monthly(result,args,entries,end,q,team,app,scope,length);
            return result;
        }
        var base=load(new Window(scope,start,day,null,null));
        var rows=base.stream().filter(r->(team.isEmpty()||str(r,"TEAM").equals(team))&&(app.isEmpty()||str(r,"APP").equals(app))).toList();
        switch(kind){

            case "reviewReturns" -> {
                var groups=returns(service,rows).stream().filter(g->g.stream().anyMatch(r->matches(r,q))).toList();
                page(result,args,groups,g->Arrays.asList(g.get(0).get("NOMBRE"),g.get(1).get("NOMBRE")));
            }
            case "reviewSalsa" -> assignments(result,args,rows,day,app,"salsa",q);
            case "reviewIds" -> assignments(result,args,rows,day,app,"ids",q);
            case "reviewDates","reviewPhones" -> assignments(result,args,rows,day,app,kind.equals("reviewDates")?"dates":"suggest",q);
            case "issues","dates","amounts","suggest" -> assignments(result,args,kind.equals("suggest")?base:rows,day,app,kind,q);
            default -> throw new IllegalArgumentException("Vista desconocida.");
        }
        return result;
    }

    @GetMapping("/vinculos")
    public Map<String,Object> links(HttpSession session,@RequestParam(defaultValue="false") boolean same,@RequestParam String app,@RequestParam String id,
                                   @RequestParam(defaultValue="") String phone,@RequestParam(defaultValue="") String q){
        if(access.scope(session)!=null)throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        String person=service.jdbc().queryForList("select person from p_link where app=? and sid=?",String.class,app,id)
                .stream().findFirst().orElse(app+":"+id);
        var candidates=service.jdbc().queryForList("""
            select a.app,a.sid,a.team,a.nombre,a.phone,coalesce(l.person,a.app||':'||a.sid) person from (
              select app,sid,team,nombre,phone,row_number() over(partition by app,sid order by w desc,team) rn from (
                select app,sid,w,team,nombre,phone from p_member
                union all select app,sid,w,null,nombre,null from p_alias
              ) accounts
            ) a left join p_link l on a.app=l.app and a.sid=l.sid
            where rn=1 and not (a.app=? and a.sid=?) order by a.nombre,a.sid
            """,app,id);
        var linked=candidates.stream().filter(r->person.equals(r.get("PERSON"))).toList();
        var used=linked.stream().map(r->r.get("APP")).collect(Collectors.toSet());
        String search=fold(q);
        var choices=candidates.stream().filter(r->!person.equals(r.get("PERSON")))
            .filter(r->same?app.equals(r.get("APP")):!app.equals(r.get("APP"))&&!used.contains(r.get("APP")))
            .filter(r->search.isEmpty()?phone.length()>=9&&phone.equals(str(r,"PHONE").replaceAll("[^0-9]","")):
                    matches(r,search)||fold(str(r,"APP")+" "+str(r,"TEAM")).contains(search))
            .sorted(Comparator.comparing(r->!search.equals(str(r,"SID")))).limit(40).toList();
        return Map.of("linked",linked,"choices",choices);
    }

    private void notes(Map<String,Object> out,Map<String,String> args,String team,String app,String q,String kind,String scope){
        boolean notes=kind.equals("notes");
        String source="""
            from (
              select m.*,row_number() over(partition by m.app,m.sid,m.team order by m.w desc) rn
              from p_member m
              left join p_choice c on c.w=m.w and c.app=m.app and c.sid=m.sid
              where (?='' or m.team=?) and (?='' or m.app=?)
              and (m.team=c.team or not exists(select 1 from p_member t where t.w=m.w and t.app=m.app and t.sid=m.sid and t.team<>m.team))
            ) a
            """+(notes?" join p_note n on a.app=n.app and a.sid=n.sid and a.team=n.team ":"")+" where a.rn=1 ";
        String cols="select cast(a.w as varchar) w,a.app,a.sid,a.team,a.nombre,a.phone,cast(a.joined as varchar) joined,coalesce(l.person,a.app||':'||a.sid) person";
        var list=service.jdbc().queryForList(cols+(notes?",n.seq,n.created,n.body,n.author ":" ")+
            source.replace("where a.rn=1","left join p_link l on l.app=a.app and l.sid=a.sid where a.rn=1")+
            (notes?"order by n.seq desc":"order by a.nombre,a.app,a.sid,a.team"),team,team,app,app);
        if(scope!=null){
            var allowed=service.currentAccounts(scope);
            list.removeIf(r->!allowed.contains(accountKey(r)));
        }
        list.removeIf(r->!matches(r,q)&&!fold(str(r,"BODY")).contains(q));
        page(out,args,list,r->Arrays.asList(r.get("NOMBRE"),r.get("APP"),r.get("TEAM"),r.get("CREATED")));
    }

    private static Map<String,Object> monthlyAccount(Map<String,Object> row,String scope){
        if(scope==null)return row;
        if(!scope.equals(row.get("TEAM")))return Map.of("APP","Cobró","hidden",true);
        var visible=new LinkedHashMap<>(row);
        visible.remove("AGENCY");
        visible.remove("N");
        return visible;
    }

    private void monthly(Map<String,Object> out,Map<String,String> args,List<Map<String,Object>> all,LocalDate day,String q,String team,String app,String scope,int length){
        out.put("weeksInMonth",length);
        var rows=all.stream().filter(r->(team.isEmpty()||team.equals(r.get("TEAM")))&&(app.isEmpty()||app.equals(r.get("APP")))).toList();
        var coverage=new TreeMap<String,Set<String>>();
        for(var r:rows)coverage.computeIfAbsent(str(r,"APP"),k->new TreeSet<>()).add(str(r,"W"));
        var people=new LinkedHashMap<String,Map<String,List<Map<String,Object>>>>();
        for(var r:all)if(app.isEmpty()||app.equals(r.get("APP")))
            people.computeIfAbsent(str(r,"PERSON"),k->new TreeMap<>()).computeIfAbsent(str(r,"W"),k->new ArrayList<>()).add(r);
        var fixed=new ArrayList<Map<String,Object>>();
        var totals=new TreeMap<String,Integer>();
        int eligible=0;
        for(var weeks:people.values()){
            var closing=weeks.getOrDefault(day.toString(),List.of());
            var owners=closing.stream().filter(r->paid(r)&&r.get("TEAM")!=null).toList();
            if(owners.isEmpty())owners=closing.stream().filter(r->r.get("TEAM")!=null).toList();
            var names=owners.stream().map(r->str(r,"TEAM")).distinct().toList();
            String owner=names.size()==1?names.get(0):"Por asignar";
            if(!team.isEmpty()&&(names.size()!=1||!team.equals(owner)))continue;
            var account=owners.isEmpty()?weeks.values().stream().flatMap(Collection::stream).findFirst().orElseThrow():owners.get(0);
            var days=new ArrayList<List<Map<String,Object>>>();
            int count=0;
            for(int i=length-1;i>=0;i--){
                var paidRows=weeks.getOrDefault(day.minusWeeks(i).toString(),List.of()).stream().filter(PanelPages::paid).toList();
                if(!paidRows.isEmpty())count++;
                // Only disclose the fact of payment when a previous team handled the account.
                days.add(paidRows.stream().map(r->monthlyAccount(r,scope)).distinct().toList());
            }
            if(count<length-1)continue;
            totals.merge(owner,1,Integer::sum);
            if(count==length)eligible++;
            if("eligible".equals(args.get("draw"))&&count!=length)continue;
            if("partial".equals(args.get("draw"))&&count!=length-1)continue;
            if(weeks.values().stream().flatMap(Collection::stream).anyMatch(r->(scope==null||scope.equals(r.get("TEAM")))&&matches(r,q)))
                fixed.add(Map.of("r",monthlyAccount(account,scope),"owner",owner,"days",days,"count",count));
        }
        out.put("eligible",eligible);
        out.put("unassigned",rows.stream().filter(r->paid(r)&&r.get("TEAM")==null).count());
        out.put("identityChecks",coincidences(service,rows,false).size());
        out.put("unconfirmed",rows.stream().filter(PanelPages::pendingAmount).count());
        out.put("totals",totals);
        out.put("coverage",coverage);
        page(out,args,fixed,entry->{
            var columns=new ArrayList<Object>();
            columns.add(((Map<?,?>)entry.get("r")).get("NOMBRE"));
            columns.add(entry.get("owner"));
            columns.add(entry.get("count"));
            for(Object group:(Collection<?>)entry.get("days"))
                columns.add(((List<?>)group).stream().map(r->((Map<?,?>)r).get("APP").toString()).collect(Collectors.joining(",")));
            return columns;
        });
    }

    static boolean invalidDate(Map<String,Object> r){
        return r.get("TEAM")!=null && (r.get("JOINED")==null||str(r,"JOINED").compareTo(str(r,"W"))>=0);
    }

    static boolean pendingAmount(Map<String,Object> r){
        return r!=null && r.get("PRODUCTION")!=null && r.get("USD")==null
                && (paid(r)||"SUPERLIVE".equals(r.get("APP"))||"OLIVE".equals(r.get("APP")));
    }

    static String accountKey(Map<String,Object> row){
        return str(row,"APP")+":"+str(row,"SID");
    }
    static List<List<Map<String,Object>>> salsaChecks(PanelService service,List<Map<String,Object>> rows){
        var candidates=rows.stream().filter(r->"SALSA".equals(r.get("APP"))&&paid(r)).toList();
        return coincidences(service,candidates,false);
    }
    static List<List<Map<String,Object>>> returns(PanelService service,List<Map<String,Object>> rows){
        return groups(service,rows,false,true);
    }
    static List<List<Map<String,Object>>> coincidences(PanelService service,List<Map<String,Object>> rows,boolean byId){
        return groups(service,rows,byId,false);
    }
    private static List<List<Map<String,Object>>> groups(PanelService service,List<Map<String,Object>> rows,boolean byId,boolean same){
        Map<String,Set<String>> excluded=new HashMap<>();
        service.jdbc().query("select first_key,second_key from p_distinct_account",rs->{
            excluded.computeIfAbsent(rs.getString(1),key->new HashSet<>()).add(rs.getString(2));
            excluded.computeIfAbsent(rs.getString(2),key->new HashSet<>()).add(rs.getString(1));
        });
        var phones=new TreeMap<String,List<Map<String,Object>>>();
        for(var r:rows){
            String phone=str(r,"PHONE").replaceAll("[^0-9]","");
            String key=byId?str(r,"SID").trim():phone;
            if(byId?!key.isBlank():key.length()>=9)phones.computeIfAbsent(same?str(r,"APP")+":"+key:key,k->new ArrayList<>()).add(r);
        }
        var pending=new ArrayList<List<Map<String,Object>>>();
        for(var group:phones.values()){
            if(group.size()<2)continue;
            var visible=group.stream().filter(a->group.stream().anyMatch(b->
                (same||!Objects.equals(a.get("APP"),b.get("APP"))||(!byId&&"SALSA".equals(a.get("APP"))&&paid(a)&&paid(b)))&&!Objects.equals(a.get("PERSON"),b.get("PERSON"))
                &&!excluded.getOrDefault(accountKey(a),Set.of()).contains(accountKey(b)))).toList();
            if(visible.size()>1)pending.add(visible);
        }
        return pending;
    }

    private void assignments(Map<String,Object> out,Map<String,String> args,List<Map<String,Object>> rows,
                             LocalDate day,String app,String kind,String q){
        if(kind.equals("suggest")||kind.equals("ids")||kind.equals("salsa")){
            var groups=kind.equals("salsa")?salsaChecks(service,rows):coincidences(service,rows,kind.equals("ids"));
            var matches=groups.stream().filter(rs->rs.stream().anyMatch(r->matches(r,q))).toList();
            page(out,args,matches,rs->Arrays.asList(rs.get(0).get("NOMBRE"),rs.get(1).get("NOMBRE")));
            return;
        }
        if(kind.equals("amounts")){
            var pending=rows.stream().filter(PanelPages::pendingAmount).toList();
            page(out,args,pending,r->Arrays.asList(r.get("NOMBRE"),r.get("APP"),r.get("TEAM"),r.get("PRODUCTION")));
            return;
        }
        if(kind.equals("dates")){
            var missing=rows.stream().filter(r->invalidDate(r)&&matches(r,q)).toList();
            page(out,args,missing,r->Arrays.asList(r.get("NOMBRE"),r.get("APP"),r.get("TEAM"),r.get("JOINED")));
            return;
        }
        var payments=rows.stream().filter(r->r.get("PRODUCTION")!=null).toList();
        out.put("payments",payments.size());
        out.put("assigned",payments.stream().filter(r->r.get("TEAM")!=null).count());
        out.put("byTeam",payments.stream().filter(r->r.get("TEAM")!=null).collect(Collectors.groupingBy(r->str(r,"TEAM"),Collectors.counting())));
        out.put("paid",payments.stream().filter(r->r.get("TEAM")!=null&&paid(r)).collect(Collectors.groupingBy(r->str(r,"TEAM"),Collectors.counting())));
        out.put("repeated",service.jdbc().queryForList("select app,sid,team from p_repeated where w=? and (?='' or app=?)",day,app,app));
        out.put("claims",service.jdbc().queryForList("""
            select app,sid,team from (select app,sid,team,count(*) over(partition by app,sid) n
            from p_member where w=?) c where n>1
            """,day));
        out.put("unassignedPaid",payments.stream().filter(r->paid(r)&&r.get("N")==null).count());
        out.put("unassigned",payments.stream().filter(r->r.get("TEAM")==null&&r.get("N")==null).count());
        out.put("conflicts",rows.stream().filter(r->r.get("TEAM")==null&&r.get("N")!=null).count());
        out.put("dates",rows.stream().filter(PanelPages::invalidDate).count());
        out.put("amounts",rows.stream().filter(PanelPages::pendingAmount).count());
        String status=args.getOrDefault("status","");
        var issues=rows.stream().filter(r->switch(status){
            case "unassigned" -> r.get("N")==null;
            case "conflicts" -> r.get("N")!=null&&r.get("TEAM")==null;
            default -> true;
        }).filter(r->(r.get("TEAM")==null||((Number)r.getOrDefault("N",0)).intValue()>1)&&matches(r,q))
            .sorted(Comparator.comparingInt(r->-((Number)r.getOrDefault("N",0)).intValue())).toList();
        page(out,args,issues,r->Arrays.asList(r.get("APP"),r.get("NOMBRE"),r.get("N")));
    }
}
