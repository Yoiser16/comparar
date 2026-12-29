'use strict';

function coverageFor(day,selectedApp,selectedTeam){
 const relevant=(data.coverage||[]).filter(c=>(!selectedApp||c.APP===selectedApp)&&(!selectedTeam||c.TEAM===selectedTeam));
 const loads=relevant.filter(c=>c.CIERRE===day);
 const prior=relevant.filter(c=>c.CIERRE===shift(day,-7));
 const platforms=[...new Set([...loads,...prior].map(c=>c.APP))];
 if(selectedApp&&!platforms.length)platforms.push(selectedApp);
 const missing=[];
 for(const platform of platforms){
  const actual=loads.filter(c=>c.APP===platform).map(c=>c.TEAM);
  const expected=prior.filter(c=>c.APP===platform).map(c=>c.TEAM);
  if(!actual.length){missing.push(platform+' · falta el corte');continue}
  if(data.admin&&!selectedTeam&&platform!=='SUPERLIVE'){
   for(const t of data.teams.filter(t=>t.ACTIVE))expected.push(t.TEAM);
  }
  const pending=[...new Set(expected)].filter(t=>!actual.includes(t));
  if(pending.length)missing.push(platform+' · '+pending.join(', '));
 }
 return {loads,platforms,missing};
}

const ratio=(n,d)=>d?Math.round(100*n/d)+' %':'Sin base';
function historyChart(history){
 const entries=history.filter(x=>x.PAID&&value(x)!=null);
 if(!history.length)return '<p class="noteEmpty">Aún no hay cierres registrados para esta cuenta.</p>';
 const current=history[0],last=entries[0],values=entries.map(value);
 const series=history.slice(0,6).reverse(),max=Math.max(1,...series.map(r=>value(r)||0));
 let streak=0;
 for(const row of history){
  if(!row.PAID||row.W!==shift(current.W,-7*streak))break;
  streak++;
 }
 const fmt=v=>unit(current)==='USD'?money(v):num(Math.round(v))+' monedas';
 const stats=entries.length?[
  [unit(current)==='USD'?'Mayor cobro':'Máximo con cobro',fmt(Math.max(...values))],
  ['Promedio con cobro',fmt(values.reduce((a,b)=>a+b,0)/values.length)],
  ['Último cobro',dateLabel(last.W)],['Semanas seguidas con cobro',num(streak)]
 ]:[];
 return `<section class="resultPlot"><div class="plotHeading"><h3>Últimos cierres</h3><span>${unit(current)==='USD'?'Pago en USD':'Producción en monedas'}</span></div>
 ${series.map((x,i)=>`<div class="plotLine ${i===series.length-1?'recent':''}"><span>${dateLabel(x.W)}</span><div aria-hidden="true"><i style="width:${Math.max(0,value(x)||0)*100/max}%"></i></div><b>${value(x)==null?'Sin dato':num(value(x))}</b></div>`).join('')}
 </section>${stats.length?`<dl class="resultFacts">${stats.map(([key,val])=>`<div><dt>${key}</dt><dd>${val}</dd></div>`).join('')}</dl>`:'<p class="muted">Aún no hay cobros confirmados.</p>'}`;

}

const cleanPhone=r=>(r.PHONE||'').replace(/\D/g,'');
const describe=r=>title(r)+' · '+r.APP+' · ID '+r.SID+' · '+(r.TEAM||'Por asignar');
function linkEditor(r){
 if(!data.admin)return '';
 return `<details id="connections"><summary>Vincular cuentas o registrar un reintegro</summary>
 <div id="linked"></div>
 ${r.PERSON.startsWith('P:')?`<form data-op="unlink" data-index="${r.index}"><input type="hidden" name="person" value="${esc(r.PERSON)}"><button>Desvincular esta cuenta</button></form>`:''}

 <form data-op="link" data-index="${r.index}">
 <label>Tipo de vínculo<select id="linkMode"><option value="other">Entre aplicaciones</option><option value="same">Reintegro o cambio de ID · ${esc(r.APP)}</option></select></label>
 <p id="linkHint" class="muted">El teléfono solo sugiere coincidencias. El vínculo cuenta a la persona una vez y conserva los pagos de cada cuenta.</p>
 <label><span id="linkSearch">Buscar en otra aplicación</span><input type="search" id="findAccount" placeholder="Nombre o ID"></label>
 <label>Cuenta que pertenece a la misma persona<select required id="pairAccount"></select></label>
 <div id="pairPreview" aria-live="polite"></div><p role="alert" hidden></p>
 <label class="check-line"><input type="checkbox" required> Confirmo que es la misma streamer</label>
 ${submit('Vincular cuentas')}</form></details>`;
}
