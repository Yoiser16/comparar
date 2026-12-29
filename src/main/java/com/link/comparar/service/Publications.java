package com.link.comparar.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import jakarta.annotation.PostConstruct;
import java.time.LocalDate;
import java.util.*;
import static com.link.comparar.service.PanelService.check;

/** Only the current revision is read by payroll and weekly reports. */
@Service
public class Publications {
    private final JdbcTemplate db;
    private static final List<String> TEAM=List.of("p_member","p_repeated","p_join_fix","p_choice");
    private static final List<String> SHARED=List.of("p_pay","p_alias","p_olive");
    private static final String HISTORY="historico_ingresos";
    public Publications(PanelService panel){db=panel.jdbc();}
    record Rev(String id,String label,LocalDate day,String app,String team,String parent,boolean active){}
    @PostConstruct void init(){
        db.execute("""
            create table if not exists p_publication(
            rev varchar(36) primary key,label varchar(1000) not null,w date,app varchar(16),team varchar(80),
            parent_id varchar(36),active boolean not null,created timestamp default current_timestamp,
            action_name varchar(40),ended timestamp,reason varchar(40),actor varchar(80) default 'Administración')
            """);
        db.execute("create index if not exists idx_pub_label on p_publication(label,active)");
        db.execute("create table if not exists p_pub_mutex(k int primary key)");
        db.update("merge into p_pub_mutex key(k) values(1)");
        var tables=new ArrayList<>(TEAM);tables.addAll(SHARED);tables.add(HISTORY);
        for(String t:tables){
            db.execute("create table if not exists archive_"+t+" as select cast(null as varchar(36)) revision,x.* from "+t+" x where 1=0");
            db.execute("create index if not exists idx_archive_"+t+" on archive_"+t+"(revision)");
        }
        db.execute("alter table archive_p_olive add column if not exists exchange_rate decimal(22,6)");
        // Register only existing panel rosters. Never infer a roster from a legacy label.
        db.update("""
            insert into p_publication(rev,label,w,app,team,active,action_name,actor)
            select random_uuid(),cast(w as varchar)||' · '||app||' · '||team,w,app,team,true,'Existente','Sistema'
            from (select distinct w,app,team from p_member where app in ('SALSA','LIVEJOY','OLIVE')) r
            where not exists(select 1 from p_publication v where v.w=r.w and v.app=r.app and v.team=r.team and v.active)
            """);
    }
    private void lock(){db.queryForObject("select k from p_pub_mutex where k=1 for update",Integer.class);}
    private Rev find(String condition,String key){
        return db.query("select * from p_publication where "+condition,(r,i)->new Rev(r.getString("rev"),r.getString("label"),
            r.getObject("w",LocalDate.class),r.getString("app"),r.getString("team"),r.getString("parent_id"),r.getBoolean("active")),key)
            .stream().findFirst().orElse(null);
    }
    private Rev current(String label){return find("active and label=?",label);}
    private int count(String sql,Object... args){return db.queryForObject("select count(*) from "+sql,Integer.class,args);}
    private Rev create(String label,LocalDate w,String app,String team,String parent,String action){
        String id=UUID.randomUUID().toString();
        db.update("insert into p_publication(rev,label,w,app,team,parent_id,active,action_name) values(?,?,?,?,?,?,true,?)",id,label,w,app,team,parent,action);
        return current(label);
    }
    private void archive(Rev v,String reason){
        db.update("insert into archive_historico_ingresos select ?,h.* from historico_ingresos h where periodo_comparacion=?",v.id,v.label);
        if(v.day!=null){
            for(String t:TEAM) db.update("insert into archive_"+t+" select ?,x.* from "+t+" x where w=? and app=? and team=?",v.id,v.day,v.app,v.team);
            for(String t:SHARED) db.update("insert into archive_"+t+" select ?,x.* from "+t+" x where w=? and app=?",v.id,v.day,v.app);
        }
        db.update("update p_publication set active=false,ended=current_timestamp,reason=? where rev=?",reason,v.id);
    }
    // Called inside the same transaction as roster replacement, before any write.
    public void publishing(String label,LocalDate w,String app,String team){
        lock();
        Rev old=current(label);
        if(old==null)check(count("historico_ingresos where periodo_comparacion=?",label)==0,
            "Ya existe un período antiguo con ese nombre. No se ha reemplazado.");
        if(old!=null){
            check(w.equals(old.day)&&team.equals(old.team)&&app.equals(old.app),"Este período corresponde a otra publicación.");
            archive(old,"Reemplazada");
        }
        create(label,w,app,team,old==null?null:old.id,"Publicada");
    }
    private void withdraw(Rev v){
        db.update("delete from historico_ingresos where periodo_comparacion=?",v.label);
        if(v.day==null)return;
        for(String t:TEAM)db.update("delete from "+t+" where w=? and app=? and team=?",v.day,v.app,v.team);
        if(count("p_publication where active and w=? and app=?",v.day,v.app)==0 &&
            count("p_member where w=? and app=?",v.day,v.app)==0)
            for(String t:SHARED)db.update("delete from "+t+" where w=? and app=?",v.day,v.app);
    }
    private void copy(String table,Rev source){
        db.update("insert into "+table+" select * except(revision) from archive_"+table+" where revision=?",source.id);
    }
    private void install(Rev src,String parent){
        check(src!=null&&!src.active,"Versión no disponible.");
        check(count("historico_ingresos where periodo_comparacion=?",src.label)==0,"El período ya existe. No se sobrescribió.");
        if(src.day!=null){
            if(count("p_pay where w=? and app=?",src.day,src.app)==0){
                for(String t:SHARED)copy(t,src);
            }else{
                // Other teams still use the shared report. Preserve their confirmed payments.
                String cols="sid,production,agency"+("LIVEJOY".equals(src.app)?",usd":"");
                if("OLIVE".equals(src.app)){
                    String current="select sid,points,tier,exchange_rate from p_olive where w=? and app=?";
                    String archived="select sid,points,tier,exchange_rate from archive_p_olive where revision=?";
                    check(db.queryForList(current+" except "+archived,src.day,src.app,src.id).isEmpty()
                        &&db.queryForList(archived+" except "+current,src.id,src.day,src.app).isEmpty(),
                        "Los puntos o niveles de Olive no coinciden con el corte compartido.");
                }
                String live="select "+cols+" from p_pay where w=? and app=?";
                String saved="select "+cols+" from archive_p_pay where revision=?";
                check(db.queryForList(live+" except "+saved,src.day,src.app,src.id).isEmpty()
                    &&db.queryForList(saved+" except "+live,src.id,src.day,src.app).isEmpty(),
                    "El reporte compartido cambió. No se modificó ninguna nómina.");
            }
            for(String t:TEAM){
                if(t.equals("p_choice"))check(count("archive_p_choice a join p_choice b on a.w=b.w and a.app=b.app and a.sid=b.sid where a.revision=?",src.id)==0,
                    "Se reasignó una cuenta de este cierre. Revisa el conflicto antes de restaurar.");
                copy(t,src);
            }
        }
        copy(HISTORY,src);
        create(src.label,src.day,src.app,src.team,parent,"Restaurada");
    }
    private void undo(Rev v){
        archive(v,"Retirada");
        withdraw(v);
        if(v.parent!=null){
            Rev previous=find("rev=?",v.parent);
            check(previous!=null,"No se encontró la versión anterior.");
            install(previous,previous.parent);
        }
    }
    @Transactional public void remove(String label){
        lock();
        Rev v=current(label);
        if(v==null){
            check(count("historico_ingresos where periodo_comparacion=?",label)>0,"Este período ya no está disponible.");
            v=create(label,null,null,null,null,"Solo histórico");
        }
        undo(v);
    }
    @Transactional public void change(String id,boolean restore){
        lock();
        Rev src=find("rev=?",id);
        check(src!=null&&src.active!=restore,"La publicación cambió. Actualiza la lista.");
        if(!restore){undo(src);return;}
        Rev live=current(src.label);
        if(live!=null){
            check(Objects.equals(live.day,src.day),"El tipo de período cambió.");
            archive(live,"Reemplazada");
            withdraw(live);
        }
        install(src,live==null?null:live.id);
    }
    public boolean linked(){return count("p_publication where active and w is not null")>0;}
    public List<Map<String,Object>> list(String mode,String q,int offset){
        String filter=switch(mode){
            case "trash"->"not active and reason='Retirada'";
            case "versions"->"not active and reason='Reemplazada'";
            default->"active and w is not null";};
        return db.queryForList("""
            select count(*) over() as total_rows,rev,label,action_name,actor,cast(created as varchar) created,cast(ended as varchar) ended,
                   parent_id is not null has_previous,w is not null in_panel
            from p_publication where
            """+filter+" and locate(lower(?),lower(label))>0 order by coalesce(ended,created) desc,rev limit 11 offset ?",q,offset);
    }
}
