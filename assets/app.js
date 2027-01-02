'use strict';
var U={soh:'%',soc:'%',auton:'km',tamb:'°C',vel:'km/h',fuel:'%',vpack:'V',ipack:'A',cmax:'V',cmin:'V',cavg:'V',socmax:'%',socmin:'%',socavg:'%',tmax:'°C',tmin:'°C',tavg:'°C',tin:'°C',tout:'°C',tobj:'°C',ireq:'A',v12:'V',tdcp:'°C',tdcn:'°C',delta:'mV',pot:'kW'},
DEC={auton:0,tamb:0,vel:0,fuel:1,vpack:1,ipack:1,cmax:3,cmin:3,cavg:3,soh:1,soc:1,socmax:1,socmin:1,socavg:1,v12:1,pot:1,ireq:1},
TEMP=['tmax','tmin','tavg','tin','tout','tobj','tdcp','tdcn'],BAT=['soh','soc','ncel','vpack','ipack','pot','delta','cmax','cmin','cavg','ncmax','ncmin'],CARG=['socmax','socmin','socavg','ireq','erest','bal','est','v12'],
ORD=['soh','soc','vpack','ipack','cmax','cmin','cavg','ncmax','ncmin'].concat(CARG.slice(0,3),TEMP,CARG.slice(3)),
GRA=['soc','auton','pot','tamb','vel'],
LOC={es:'es-ES',en:'en-GB',pt:'pt-PT',zh:'zh-CN'},NOM={es:'Español',en:'English',pt:'Português',zh:'中文'};
var SIS=window.App?JSON.parse(App.sistema()):{version:'–',codigo:'–',paquete:'–',equipo:'–',android:'–',webview:'–'};
var D={},C=null,CC=null,UP=null,BT=null,OB={},H=[],lang='es',est={c:'listo'},demo=false,corriendo=false,cuando=null,acabada=false,pag='res',abierto={},noche=false,temaModo='auto';
var LOG=[];var autoG=false;
function logln(s){var d=new Date();var hh=('0'+d.getHours()).slice(-2)+':'+('0'+d.getMinutes()).slice(-2)+':'+('0'+d.getSeconds()).slice(-2);LOG.push('['+hh+'] '+s);if(LOG.length>600)LOG.shift();var p=$('diag');if(p){p.textContent=LOG.join('\n');p.scrollTop=p.scrollHeight}}
var $=function(i){return document.getElementById(i)},T=function(k){return TXT[lang][k]};
function num(v,d){v=Math.abs(v)<.5*Math.pow(10,-(d||0))?0:v;return new Intl.NumberFormat(LOC[lang],{minimumFractionDigits:d||0,maximumFractionDigits:d||0,useGrouping:false}).format(v)}
function nom(k){return k==='ncel'?T('ncel'):T('k')[k]}
// Celdas en serie: las contadas una a una o, si no llegan, tensión total entre media (debe salir casi entero).
function val(k){return D[k]&&typeof D[k].n==='number'?D[k].n:null}
function txt(k){var d=D[k];if(d&&d.s)return d.s;if(d&&typeof d.i==='number')return String(d.i);var v=val(k);return v===null?'–':num(v,DEC[k])+(U[k]?' '+U[k]:'')}
function lee(k){return val(k)===null?'':U[k]||''}
var MSGERR={nosdk:'nosdkm',sdktimeout:'sdktimeoutm'};function estado(){var s=T(MSGERR[est.c]||est.c)||'';if(est.c==='fin')s=(est.nc?s:T('fin0')).replace('{a}',est.ok).replace('{b}',est.mal).replace('{c}',est.nc);if(est.p)s+=' '+est.p;$('est').textContent=s;$('est').className=est.err?'mal':'';
 $('sub').textContent=cuando&&!demo?T('cuando')+': '+hora(cuando):T('aviso')}
// Tarjeta grande. Al tocarla se abre debajo la explicación.
function tarjeta(k,o){o=o||{};var v=val(k),sv=D[k]&&D[k].s,x=o.x||'';
 var cuerpo=v!==null?num(v,DEC[k])+'<i>'+lee(k)+'</i>':(sv||'–');
 var h='<button data-k="'+k+'" aria-expanded="'+(abierto.t===k)+'" class="'+(o.g?'g':'')+'"><span class="t">'+(o.n||nom(k))+'</span><b class="'+(o.c||'')+'">'+cuerpo+'</b>'+(o.g&&v!==null?'<span class="niv"><span style="width:'+Math.max(0,Math.min(100,v||0))+'%"></span></span>':'')+'<span class="x">'+x+'</span></button>';
 return h+(abierto.t===k?'<p class="ex">'+T('e')[k]+'</p>':'')}
function fila(k){return '<button data-k="'+k+'" aria-expanded="'+(abierto.f===k)+'"><span>'+nom(k)+'</span><span class="'+(val(k)===null?'no':'')+'">'+txt(k)+'</span></button>'+(abierto.f===k?'<p class="ex">'+T('e')[k]+'</p>':'')}
// Tarjeta de modelo: nombre comercial (B05, elegido o autodetectado) y, si el coche da un código interno (A03), debajo en pequeño.
function cardModelo(){var f=modeloActual(),d=D.modelo&&D.modelo.s?D.modelo.s:'',nombre=f||d||null,sub=(f&&d&&f!==d)?T('modint')+' '+d:'';
 return '<button data-k="modelo" aria-expanded="'+(abierto.t==='modelo')+'"><span class="t">'+nom('modelo')+'</span><b>'+(nombre||'\u2013')+'</b>'+(sub?'<span class="x">'+sub+'</span>':'')+'</button>'+(abierto.t==='modelo'?'<p class="ex">'+T('e').modelo+'</p>':'')}
// Color de la bateria 12V: verde 12-15V (ok), ambar 12-12,2 (flojeando), rojo <12 o >15 (mal/sobretension)
function clsV12(v){return v==null?'':((v<12||v>15)?'c-bad':(v<12.2?'c-warn':'c-ok'))}
// Temp. exterior: usa la del coche; si no la da (0 o nada) y el OBD trae la ambiente real (0146), muestra esa
function cardTamb(){var tc=val('tamb');if((tc==null||tc===0)&&OB.tambObd!=null){return '<button data-k="tamb" aria-expanded="'+(abierto.t==='tamb')+'"><span class="t">'+nom('tamb')+'</span><b>'+num(OB.tambObd,0)+'<i>'+lee('tamb')+'</i></b></button>'+(abierto.t==='tamb'?'<p class="ex">'+T('e').tamb+'</p>':'')}return tarjeta('tamb',{})}
function pinta(){
 document.documentElement.lang=lang;medida();
 [].forEach.call(document.querySelectorAll('[data-t]'),function(e){e.textContent=T(e.getAttribute('data-t'))});
 $('idi').innerHTML=Object.keys(NOM).map(function(i){return '<button data-i="'+i+'" class="'+(i===lang?'on':'')+'" aria-pressed="'+(i===lang)+'">'+NOM[i]+'</button>'}).join('');
 $('tema').textContent=T('tema_'+temaModo);
 var q=$('sel').value||'delta';$('sel').innerHTML=GRA.map(function(k){return '<option value="'+k+'"'+(k===q?' selected':'')+'>'+nom(k)+'</option>'}).join('');
 $('ver').textContent=SIS.version;modelo();
 pagina();sistema();estado();datos();if(typeof pintaUlt==='function')pintaUlt()}
function pagina(){['res','ce','env','av','ob','ac','mo','ad'].forEach(function(p){$(p).hidden=p!==pag});$('mando').hidden=pag==='ac'||pag==='mo'||pag==='ob'||pag==='env'||pag==='ad';[].forEach.call($('nav').children,function(b){var y=b.getAttribute('data-p')===pag;b.className=y?'on':'';b.setAttribute('aria-current',y?'page':'false')})}
function datos(){
 $('ej').hidden=!demo;if(!est.err)$('bDx').hidden=true;$('bL').hidden=corriendo;$('bP').hidden=!corriendo;$('bL').textContent=T(cuando&&!demo?'otravez':'leer');
 $('bS').disabled=$('bD').disabled=$('bE').disabled=corriendo;$('bS').style.opacity=$('bD').style.opacity=$('bE').style.opacity=corriendo?.4:1;
 $('tar').innerHTML=tarjeta('soc',{n:T('carga')})+tarjeta('auton',{})+tarjeta('pot',{})+cardTamb()+(ov('v12')!=null?'<button class="'+clsV12(ov('v12'))+'"><span class="t">'+onom('v12')+'</span><b>'+num(ov('v12'),1)+'<i>V</i></b></button>':'')+cardModelo();
 $('hero').innerHTML=saludHero();
 var vb=$('vinbox');
 if(vb){if(OB.vin){var v=(''+OB.vin).replace(/[^A-Za-z0-9]/g,'');vb.style.display='';vb.innerHTML=T('vin')+': <b>'+v+'</b>'}else if(Object.keys(OB).length>0){vb.style.display='';vb.textContent=T('vin')+': '+T('vinno')}else{vb.style.display='none'}}
 if(pag==='env')renderEnv();
 if(OB.cvMax!=null&&OB.cvMin!=null)OB.delta=(OB.cvMax-OB.cvMin)*1000;
 $('cel').innerHTML=celdasVista();$('celn').textContent='';$('ccraw').textContent='';
 $('lb').innerHTML=['soc','auton','pot','tamb','vel','modelo','fabr'].map(fila).join('');
 $('lc').innerHTML=['ecar','ptipo','marcha','fuel'].map(fila).join('');
 $('lt').innerHTML=fila('tamb');
 grafica()}
function hora(t){return new Date(t).toLocaleTimeString(LOC[lang],{hour:'2-digit',minute:'2-digit',second:'2-digit'})}
function grafica(){var k=$('sel').value,p=H.filter(function(s){return typeof s[k]==='number'});
 if(p.length<2){$('gra').innerHTML='';return}
 var ys=p.map(function(s){return s[k]}),a=Math.min.apply(0,ys),b=Math.max.apply(0,ys),m=Math.max((b-a)*.15,Math.abs(b)*.002,.5);a=a>=0?Math.max(0,a-m):a-m;b+=m;
 var fs=parseFloat(document.documentElement.style.fontSize),estrecha=innerWidth<760,W=estrecha?400:1000,Al=estrecha?220:230,t0=p[0].t,t1=p[p.length-1].t,X=function(t){return 62+(t-t0)/(t1-t0)*(W-76)},Y=function(v){return Al-34-(v-a)/(b-a)*(Al-50)},s='';
 for(var i=0;i<4;i++){var v=a+(b-a)*i/3;s+='<path d="M62 '+Y(v)+'H'+(W-14)+'" stroke="var(--l)"/><text x="54" y="'+(Y(v)+5)+'" text-anchor="end">'+num(v,1)+'</text>'}
 s+='<text x="62" y="'+(Al-8)+'">'+hora(t0)+'</text><text x="'+(W-14)+'" y="'+(Al-8)+'" text-anchor="end">'+hora(t1)+'</text>';
 s+='<polyline fill="none" stroke="var(--a)" stroke-width="2.5" points="'+p.map(function(q){return X(q.t).toFixed(1)+','+Y(q[k]).toFixed(1)}).join(' ')+'"/>';
 var u=p[p.length-1];s+='<circle cx="'+X(u.t)+'" cy="'+Y(u[k])+'" r="5" fill="var(--a)"/>';
 $('gra').innerHTML='<svg viewBox="0 0 '+W+' '+Al+'" font-size="16" fill="var(--s)" role="img" aria-label="'+nom(k)+'">'+s+'</svg>'}
window.rx=function(e){
 try{if(e&&e.t&&e.t!=='v'&&e.t!=='obd'&&e.t!=='cc')logln('['+e.t+'] '+(e.l||e.m||e.n||e.vn||e.c||''))}catch(_){}
 if(e.t==='estado'){est={c:e.c};estado();return}
 if(e.t==='v'){D[e.k]=e;cuando=Date.now()}
 else if(e.t==='bleest'){$('obdst').textContent=T('buscando')}else if(e.t==='ble'){var ml=$('btlist')._macs||{};if(!ml[e.m]){ml[e.m]=1;$('btlist').insertAdjacentHTML('beforeend',btItem(e.n,e.m,'ble'))}}else if(e.t==='blefin'){$('obdst').textContent=$('btlist').children.length?'':T('sinhall')}else if(e.t==='sppest'){}else if(e.t==='spp'){var ms=$('btlist')._macs||{};if(!ms[e.m]){ms[e.m]=1;$('btlist')._macs=ms;$('btlist').insertAdjacentHTML('beforeend',btItem(e.n,e.m,'spp'))}}else if(e.t==='sppfin'){if(!$('btlist').children.length)$('obdst').textContent=T('sinhall')}else if(e.t==='wifiest'){$('obdst').textContent=T('wifibusca')}else if(e.t==='wifi'){BT={m:e.ip,n:e.ip,tipo:'wifi'};$('obddev').textContent=T('elegido')+': '+e.ip+' (WiFi)';if($('bObd'))$('bObd').disabled=false;if($('bCel'))$('bCel').disabled=false;if(window.App&&App.ponUltObd)App.ponUltObd(e.ip+';wifi;'+e.ip)}else if(e.t==='wififin'){if(e.ok){OB={};$('obdtar').innerHTML='';$('obdcel').innerHTML='';$('obdls').innerHTML='';$('obdst').textContent=T('conectandoBt');if(window.App&&BT)App.leeObd(BT.m,'wifi')}else{var _w=$('wifirow');if(_w)_w.style.display='flex';var _wn=$('wifinota');if(_wn)_wn.style.display='block';$('obdst').textContent=T('wifinohall')}}else if(e.t==='obdpair'){if($('bPara'))$('bPara').hidden=true;$('obdst').innerHTML=T('obdpair')+' <button id="bAjBt" class="aj">'+T('abreajustes')+'</button>';var ab=$('bAjBt');if(ab)ab.onclick=function(){if(window.App&&App.abreAjustesBt)App.abreAjustesBt()}}else if(e.t==='blepem'){$('obdst').textContent=T('blepem')}else if(e.t==='faltaubic'){$('obdst').innerHTML=T('faltaubic')+' <button id="bUbic" class="aj">'+T('abreubic')+'</button>';var _u=$('bUbic');if(_u)_u.onclick=function(){if(window.App&&App.abreUbicacion)App.abreUbicacion()}}else if(e.t==='blepok'){buscaAdaptadores()}else if(e.t==='blepno'){$('obdst').textContent=T('blepno')}else if(e.t==='sinmail'){var _r=$('logr');if(_r){_r.textContent=T('sinmail');_r.style.display='block';if(_r.scrollIntoView)_r.scrollIntoView({block:'center'})}}else if(e.t==='autobuscando'||e.t==='autoreintento'){if(!corriendo&&OB.soh==null){$('obdst').textContent=T('autobusca');if($('bPara'))$('bPara').hidden=false}}else if(e.t==='autofound'){var _tp=e.tipo||'ble';autoG=!!e.g;BT={m:e.m,n:e.n,tipo:_tp};if(window.App&&App.ponUltObd)App.ponUltObd(e.m+';'+_tp+';'+(e.n||''));$('obddev').textContent=T('elegido')+': '+(e.n||e.m)+' ('+(_tp==='ble'?T('tipoBle'):T('tipoSpp'))+')';if($('bObd'))$('bObd').disabled=false;OB={};$('obdtar').innerHTML='';$('obdcel').innerHTML='';$('obdls').innerHTML='';$('obdlog').textContent='';$('obdst').textContent=T('conectandoBt');if(window.App)App.leeObd(e.m,_tp)}else if(e.t==='autovarios'){pag='ob';pagina();datos();var _h='',_m={};(e.lista||[]).forEach(function(d){if(!_m[d.m]){_m[d.m]=1;_h+=btItem(d.n,d.m,d.tipo||'ble')}});$('btlist').innerHTML=_h;$('btlist')._macs=_m;$('obddev').textContent='';$('obdst').textContent=T('autovarios');if($('bPara'))$('bPara').hidden=true}else if(e.t==='autofin'){if($('bPara'))$('bPara').hidden=true;if(OB.soh==null&&!corriendo&&$('obdst').textContent===T('autobusca'))$('obdst').textContent=''}else if(e.t==='autonone'){}else if(e.t==='obdestado'){$('obdst').textContent=T(e.c==='conectando'?'conectandoBt':'leyendoBt')}else if(e.t==='obdlog'){var _p=$('obdlog');_p.textContent+=e.l+'\n';_p.scrollTop=_p.scrollHeight}else if(e.t==='obd'){OB[e.k]=e.v;if(e.k==='vin'){var _vb=$('vinbox');if(_vb&&e.v){var _v=(''+e.v).replace(/[^A-Za-z0-9]/g,'');_vb.style.display='';_vb.innerHTML=T('vin')+': <b>'+_v+'</b>'}}}else if(e.t==='obdintento'){$('obdst').textContent=T('obdintento').replace('{n}',e.n);if($('bPara'))$('bPara').hidden=false}else if(e.t==='obdcancel'){if($('bPara'))$('bPara').hidden=true;if(autoG&&!e.parado){autoG=false;if(window.App&&App.autoBuscaOtros){App.autoBuscaOtros();return}}autoG=false;$('obdst').textContent=e.parado?T('obdcancel'):T('obdnocon')}else if(e.t==='obdfin'){autoG=false;if($('bPara'))$('bPara').hidden=true;$('obdst').textContent=e.hay?T('obdok').replace('{n}',e.hay):T('obdvacio');renderObd();if(e.vivo&&$('bDesc')){$('bDesc').hidden=false}}else if(e.t==='obdscanfin'){$('obdst').textContent=T('scanfin')}else if(e.t==='obddesc'){$('obdst').textContent=T('desconectado');if($('bDesc'))$('bDesc').hidden=true}else if(e.t==='obderr'){if($('bPara'))$('bPara').hidden=true;if($('bDesc'))$('bDesc').hidden=true;$('obdst').textContent=T('obderrm').replace('{m}',e.m||'')}else if(e.t==='upd'){UP=e;var b=$('bUp'),d=$('bUpD'),r=$('upr');b.disabled=false;var ins=$('bUpI');if(e.hay){r.textContent=T('uphay').replace('{v}',e.vn);d.hidden=false;d.textContent=T('updesc').replace('{v}',e.vn);ins.hidden=false;ins.textContent=T('instnow')}else{r.textContent=T('upday').replace('{v}',e.vn);d.hidden=true;ins.hidden=true}var av=$('updav');if(av){av.style.display=e.hay?'block':'none';if(e.hay)av.textContent=T('upaviso').replace('{v}',e.vn)}}else if(e.t==='instest'){$('upr').textContent=T('instbaja')}else if(e.t==='instok'){$('upr').textContent=T('instabre')}else if(e.t==='instperm'){$('upr').textContent=T('instpermm')}else if(e.t==='insterr'){$('upr').textContent=T('insterrm').replace('{m}',e.m||'')}else if(e.t==='updok'){$('upr').textContent=T('upok').replace('{n}',e.nombre);$('bUpD').hidden=true;$('bUpD').disabled=false}else if(e.t==='upderr'){$('upr').textContent=T('uperr').replace('{m}',e.m||'');$('bUp').disabled=false;$('bUpD').disabled=false}else if(e.t==='cc'){CC=e}else if(e.t==='finsdk'){acabada=true;est={c:'fin',ok:1,mal:0,nc:CC&&CC.hay||0};estado();var hh={t:Date.now()};GRA.forEach(function(k){hh[k]=val(k)});H.push(hh);if(H.length>1500)H.shift()}else if(e.t==='histnuevo'){if(pag==='env')renderEnv()}else if(e.t==='celdas')C=e;else if(e.t==='term'){admTerm(e)}else if(e.t==='termfin'){admTermFin(e)}
 else if(e.t==='coche'){ID=e;modelo();sistema();return}
 else if(e.t==='error'){est={c:e.c,err:1};estado();$('bDx').hidden=false;datos();return}
 else if(e.t==='fin'){if(!e.nc)C=null;acabada=true;est={c:'fin',ok:e.ok,mal:e.mal,nc:e.nc};estado();var h={t:Date.now()};GRA.forEach(function(k){h[k]=val(k)});H.push(h);if(H.length>1500)H.shift()}
 else if(e.t==='guardado'){est={c:'guardado',p:e.p};estado();return}
 else if(e.t==='noguardado'){est={c:'noguardado',err:1};estado();return}
 else if(e.t==='sinnavegador'){$('nonav').textContent=T('nonav');return}
 else if(e.t==='parado'){corriendo=false;registro();if(['conectando','leyendo','celdas'].indexOf(est.c)>=0)est={c:'parado'};estado()}
 datos()};
// Baterías por modelo, en kWh. "R" = autonomía extendida (REEV);
var GAMA={T03:['37.3','31.9','41.3'],B03:['39.8','53'],B03X:['39.8','53'],B05:['56.2','67.1'],B10:['56.2','67.1','60.8','69.7','18.8R'],B01:['43.9','56.2','60.8','67.1','69.7'],C10:['69.9','81.9','28.4R','52.9','74.9','38.7R'],C11:['78.5','81.9','43.7R'],C16:['74.9','81.9','28.4R']};
// Manda lo elegido a mano; en automático solo vale si todas las pistas dicen lo mismo.
var ID={b:'',n:[]},MOD='',BAT_KWH='';
function auto(){var v={};(SIS.pistas||[]).filter(function(x){return x.indexOf('app.')}).concat(ID.n).forEach(function(x){(String(x).replace(/^[^=]*=/,'').toUpperCase().match(/[A-Z0-9]+/g)||[]).forEach(function(p){if(GAMA[p])v[p]=1})});v=Object.keys(v);return v.length===1?v[0]:''}
function modeloActual(){return MOD||auto()}
function kwh(){return GAMA[modeloActual()]&&GAMA[modeloActual()].indexOf(BAT_KWH)>=0?parseFloat(BAT_KWH):null}
function nbat(x){return num(parseFloat(x),1)+' kWh'+(/R$/.test(x)?' REEV':'')}
function coche(){var m=modeloActual();return !m?T('nid'):(m==='?'?T('otro'):m)+(kwh()!==null?' · '+nbat(BAT_KWH):'')}
function modelo(){var m=modeloActual(),a=auto();$('bC').textContent=T('coche')+': '+(m?coche():T('elige'));
 $('detec').textContent=a?T('detok').replace('{m}',a):T('detno');
 function bt(at,v,t,on,c){return '<button data-'+at+'="'+v+'" aria-pressed="'+on+'" class="'+(on?'on ':'')+(c||'')+'">'+t+'</button>'}
 $('mMod').innerHTML=bt('m','',T('auto')+': '+(a||T('nid')),!MOD,'an')+Object.keys(GAMA).map(function(x){return bt('m',x,x,MOD===x)}).join('')+bt('m','?',T('otro'),MOD==='?');
 $('secBat').hidden=!GAMA[m];$('mBat').innerHTML=GAMA[m]?GAMA[m].map(function(x){return bt('b',x,nbat(x),BAT_KWH===x)}).join('')+bt('b','',T('nose'),kwh()===null):''}
function guarda(){if(window.App)App.ponCoche(MOD+';'+BAT_KWH);modelo();sistema();datos()}
var ODEC={soh:1,sohLeg:1,socObd:1,tambObd:0,socUser:1,socAvg:1,socMin:1,socMax:1,vpack:1,current:1,cvMax:3,cvMin:3,cvAvg:3,tMax:0,tMin:0,tAvg:0,tInlet:0,tOutlet:0,v12:1,remEner:0,delta:0},
OUNID={soh:'%',sohLeg:'%',socObd:'%',tambObd:'\u00b0C',socUser:'%',socAvg:'%',socMin:'%',socMax:'%',vpack:'V',current:'A',cvMax:'V',cvMin:'V',cvAvg:'V',tMax:'\u00b0C',tMin:'\u00b0C',tAvg:'\u00b0C',tInlet:'\u00b0C',tOutlet:'\u00b0C',v12:'V',delta:'mV'};
function onom(k){return (TXT[lang].ob||{})[k]||k}
function ov(k){return OB[k]==null?null:OB[k]}
function otxt(k){var v=ov(k);return v==null?'\u2013':num(v,ODEC[k]||0)+(OUNID[k]?' '+OUNID[k]:'')}
function renderObd(){
 OB.delta=(OB.cvMax!=null&&OB.cvMin!=null)?(OB.cvMax-OB.cvMin)*1000:null;
 OB.pot=(OB.vpack!=null&&OB.current!=null)?OB.vpack*OB.current/1000:null;
 function col(k,v){if(v==null)return '';
  if(k==='current'||k==='pot')return v>0.3?'c-charge':(v<-0.3?'c-draw':'');
  if(k==='tMax'||k==='tMin'||k==='tAvg'||k==='tambObd')return v>=45?'c-bad':(v>=38?'c-warn':(v<=2?'c-info':'c-ok'));
  if(k==='delta')return v>50?'c-bad':(v>25?'c-warn':'c-ok');
  if(k==='v12')return (v<12||v>15)?'c-bad':(v<12.2?'c-warn':'c-ok');
  if(k==='soh')return v<85?'c-bad':(v<92?'c-warn':'c-ok');
  if(k==='socUser'||k==='socMin'||k==='socMax'||k==='socAvg')return v<15?'c-bad':(v<30?'c-warn':'c-ok');
  if(k==='cvMax'||k==='cvMin'||k==='cvAvg'||k==='vpack')return 'c-info';return ''}
 function val2(k){var v=ov(k);if(v==null)return '\u2013';var sg=((k==='current'||k==='pot')&&v>0)?'+':'';return sg+num(v,ODEC[k]||0)+'<i>'+(OUNID[k]||'')+'</i>'}
 function card(k,big){var v=ov(k);return '<button class="'+(big?'g ':'')+col(k,v)+'"><span class="t">'+onom(k)+'</span><b>'+val2(k)+'</b></button>'}
 var sohv=ov('soh'),scls=col('soh',sohv);
 var bigCard=sohv!=null
   ?'<button class="g '+scls+'"><span class="t">'+onom('soh')+'</span><b>'+num(sohv,1)+'<i>%</i></b>'+(nivelSalud()?'<span class="vsub">'+T(VTXT[nivelSalud().n])+'</span>':'')+bateria(socBat(),scls,ov('current')>0.3)+'</button>'
   :(OB.socObd!=null
     ?'<button class="g c-ok"><span class="t">'+T('carga')+'</span><b>'+num(OB.socObd,1)+'<i>%</i></b><span class="vsub">'+T('cargaobd')+'</span>'+bateria(OB.socObd,'c-ok',ov('current')>0.3)+'</button>'
     :'<button class="g"><span class="t">'+onom('soh')+'</span><b style="font-size:.62em;opacity:.95;font-weight:700;line-height:1.35;margin-top:.3em">'+T('sohnc')+'</b></button>');
 var tarSoc=OB.socUser!=null?card('socUser'):(OB.socObd!=null&&sohv!=null?card('socObd'):'');
 $('obdtar').innerHTML=bigCard+tarSoc+card('vpack')+card('current')+card('pot')+(tAvgVal()!=null?'<button class="'+col('tAvg',tAvgVal())+'"><span class="t">'+onom('tAvg')+'</span><b>'+num(tAvgVal(),0)+'<i>\u00b0C</i></b></button>':card('tambObd'))+card('delta')+(ov('v12')!=null?card('v12'):'')+(sohv==null?'<p class="nota">'+T('sohncnota')+'</p>':'');
 function cn(k){return ov(k)==null?'':'<span class="x">'+T('celda')+' '+num(ov(k),0)+'</span>'}
 $('obdcel').innerHTML='<div class="tar"><button><span class="t">'+onom('cvMax')+'</span><b class="hi">'+otxt('cvMax')+'</b>'+cn('cvMaxIdx')+'</button><button><span class="t">'+onom('cvMin')+'</span><b class="lo">'+otxt('cvMin')+'</b>'+cn('cvMinIdx')+'</button><button><span class="t">'+onom('cvAvg')+(OB.cvAvg==null&&OB.cvMin!=null&&OB.cvMax!=null?' <small style="opacity:.65">'+T('est')+'</small>':'')+'</span><b>'+(OB.cvAvg!=null?otxt('cvAvg'):(OB.cvMin!=null&&OB.cvMax!=null?num((OB.cvMin+OB.cvMax)/2,3)+' V':'\u2013'))+'</b></button><button><span class="t">'+onom('delta')+'</span><b>'+otxt('delta')+'</b></button></div>';
 $('obdls').innerHTML=['sohLeg','tambObd','socAvg','socMin','socMax','tMax','tMin','tInlet','tOutlet','remEner'].map(function(k){return '<div><dt>'+onom(k)+'</dt><dd>'+otxt(k)+'</dd></div>'}).join('')}
function sistema(){$('ls').innerHTML=[['sver',SIS.version+' ('+SIS.codigo+')'],['spk',SIS.paquete],['scar',coche()],['sdis',SIS.equipo],['sand',SIS.android],['swv',SIS.webview],['span',innerWidth+' × '+innerHeight]].map(function(x){return '<div><dt>'+T(x[0])+'</dt><dd>'+String(x[1]).replace(/[&<]/g,'')+'</dd></div>'}).join('')}
function nivelSalud(){
 var soh=OB.soh==null?null:OB.soh,d=(OB.cvMax!=null&&OB.cvMin!=null)?Math.round((OB.cvMax-OB.cvMin)*1000):null;
 if(soh==null&&d==null)return null;
 var n=4;
 if(soh!=null){if(soh<80)n=Math.min(n,1);else if(soh<90)n=Math.min(n,2);else if(soh<95)n=Math.min(n,3)}
 if(d!=null){if(d>50)n=Math.min(n,1);else if(d>25)n=Math.min(n,2);else if(d>10)n=Math.min(n,3)}
 return {soh:soh,d:d,n:n}}
var VCLS=['','bad','warn','ok','ok'],VTXT=['','vRev','vVig','vBuena','vExc'];
function bateria(pct,cls,carga){var p=pct==null?0:Math.max(0,Math.min(100,pct));return '<div class="bat '+(cls||'c-ok')+'"><div class="batf" style="width:'+p+'%"></div>'+(pct!=null?'<span class="pc">'+Math.round(pct)+'%</span>':'')+(carga?'<span class="bolt">\u26a1</span>':'')+'</div>'}
// Nivel de bateria a mostrar: el SoC del modo 22 (B05) si lo hay; si no, el del PID estandar 015B (C10/B10). Ambos son reales.
function socBat(){return OB.socUser!=null?OB.socUser:(OB.socObd!=null?OB.socObd:null)}
// Temp. media REAL: la que dé el coche; si no, la media real entre máx y mín (que son valores reales medidos).
function tAvgVal(){return OB.tAvg!=null?OB.tAvg:(OB.tMax!=null&&OB.tMin!=null?(OB.tMax+OB.tMin)/2:null)}
// Identifica el fabricante por el WMI del VIN (estándar ISO, no es invento). Solo lo que es seguro.
function idCoche(v){if(!v)return'';var w=(''+v).toUpperCase().slice(0,3);var M={'LFZ':'Leapmotor','LFP':'Leapmotor'};return M[w]||''}
function saludHero(){
 var v=nivelSalud();
 if(!v){
  var sb=socBat();
  if(sb!=null)return '<div class="hero c-ok"><div class="hsoh"><span class="t">'+T('carga')+'</span><b>'+num(sb,1)+'<i> %</i></b></div><div class="hinfo"><span class="vbadge">'+T('tgen')+'</span><span class="hdet">'+T('cargaobd')+'</span><span class="hsoc">'+T('sohnc')+'</span>'+bateria(sb,'c-ok',ov('current')>0.3)+'</div></div>';
  if(OB&&Object.keys(OB).length>0)return '<div class="hero nc"><span class="t">'+T('hsalud')+'</span><b>'+T('sohnc')+'</b><span class="ncn">'+T('sohncnota')+'</span></div>';
  return '<div class="hero vacio"><b>'+T('hsin')+'</b><span>'+T('hsin2')+'</span></div>';
 }
 var soh=v.soh!=null?num(v.soh,1)+' %':'\u2013',sub='';
 if(v.d!=null)sub+='<span class="hdet">'+T('hdif').replace('{d}',v.d)+'</span>';
 if(OB.cvMin!=null&&OB.cvMax!=null)sub+='<span class="hcel">'+T('celdas2')+' '+num(OB.cvMin,3)+'\u2013'+num(OB.cvMax,3)+' V</span>';
 var sbv=socBat();if(sbv!=null)sub+='<span class="hsoc">'+T('carga')+' '+num(sbv,1)+' %</span>'+bateria(sbv,VCLS[v.n],ov('current')>0.3);
 return '<div class="hero '+VCLS[v.n]+'"><div class="hsoh"><span class="t">'+T('hsalud')+'</span><b>'+soh+'</b></div><div class="hinfo"><span class="vbadge">'+T(VTXT[v.n])+'</span>'+sub+'</div></div>'}
function celdasVista(){
 if(OB.cvMin==null&&OB.cvMax==null)return '<p class="nota">'+T('hsin2')+'</p>';
 var v=nivelSalud(),hsoh=v&&v.soh!=null?'<div class="hsoh"><span class="t">'+T('hsalud')+'</span><b>'+num(v.soh,1)+' %</b></div>':'',head=v?'<div class="hero '+VCLS[v.n]+'">'+hsoh+'<div class="hinfo"><span class="vbadge">'+T(VTXT[v.n])+'</span>'+(v.d!=null?'<span class="hdet">'+T('hdif').replace('{d}',v.d)+'</span>':'')+(OB.cvMin!=null&&OB.cvMax!=null?'<span class="hcel">'+T('celdas2')+' '+num(OB.cvMin,3)+'\u2013'+num(OB.cvMax,3)+' V</span>':'')+'</div></div>':'';
 return head+'<div class="tar" style="margin-top:.8rem"><button><span class="t">'+onom('cvMax')+'</span><b class="hi">'+otxt('cvMax')+'</b></button><button><span class="t">'+onom('cvMin')+'</span><b class="lo">'+otxt('cvMin')+'</b></button><button><span class="t">'+onom('delta')+'</span><b>'+otxt('delta')+'</b></button><button><span class="t">'+T('carga')+'</span><b>'+(OB.socUser!=null?num(OB.socUser,1)+'<i>%</i>':'\u2013')+'</b></button></div><p class="nota" style="margin-top:.8rem">'+T('celpercel')+'</p>'}
function diagnostico(){if(!window.App)return;$('secDx').hidden=false;$('dx').textContent='…';setTimeout(function(){$('dx').textContent=App.diagnostico()},30);pag='av';pagina();datos();$('secDx').scrollIntoView({block:'start'})}
function registro(){$('reg').textContent=window.App?App.registro():''}
function limpia(){D={};C=null;H=[];acabada=false;cuando=null}
function arranca(s){if(!window.App)return;limpia();demo=false;corriendo=true;est={c:'conectando'};$('bDx').hidden=true;datos();App.leer(s)}
function informe(){var l=['LeapBat-SOH '+SIS.version,'juanludetoledo',cuando?new Date(cuando).toLocaleString(LOC[lang]):'',T('coche')+': '+coche(),demo?'*** '+T('ejemplo')+' ***':'',''];
 l.push(T('dcoche'));['soc','auton','pot','tamb','vel','fuel','ecar','ptipo','marcha','modelo','fabr'].forEach(function(k){l.push('  '+nom(k)+': '+txt(k))});
 l.push('',T('viacc'));if(CC&&CC.crudo)l.push(CC.crudo);else l.push('(sin datos)');
 l.push('',ID.n.length?('ID '+ID.n.join(' | ')):'');(SIS.pistas||[]).forEach(function(x){l.push(x)});
 return l.join('\r\n')}
function ejemplo(){limpia();demo=true;
 var x={soc:64.1,auton:312,pot:-4.2,tamb:14,vel:0,fuel:0};for(var i in x)D[i]={n:x[i]};D.modelo={s:'C10'};D.fabr={s:'Leapmotor'};D.ecar={i:0};D.ptipo={i:1};D.marcha={i:0};
 CC={ok:true,hay:0,crudo:''};cuando=Date.now();acabada=true;
 for(i=0;i<24;i++){var h={t:cuando-(23-i)*15000};h.soc=64.1-i*0.02;h.auton=312-i;h.pot=-4.2+2*Math.sin(i/3);h.tamb=14;h.vel=0;H.push(h)}
 est={c:'ejemplo'};estado();datos()}
$('idi').onclick=function(e){var i=e.target.getAttribute('data-i');if(!i)return;lang=i;if(window.App)App.ponIdioma(i);pinta()};
$('tema').onclick=function(){var o=['dia','noche','auto'];temaModo=o[(o.indexOf(temaModo)+1)%3];if(temaModo<0)temaModo='auto';if(window.App&&App.ponTemaModo){App.ponTemaModo(temaModo);noche=App.nocheActiva?App.nocheActiva():(temaModo==='noche')}else{noche=temaModo==='noche'||(temaModo==='auto'&&window.matchMedia&&matchMedia('(prefers-color-scheme: dark)').matches)}pinta()};
$('nav').onclick=function(e){var p=e.target.getAttribute('data-p');if(!p)return;pag=p;abierto={};pagina();datos();sistema();$('nonav').textContent='';scrollTo(0,0)};
// Botón atrás: primero vuelve al resumen y luego sale.
function p2h(n){n=''+n;return n.length<2?'0'+n:n;}
function fechaH(t){var d=new Date(t);return p2h(d.getDate())+'/'+p2h(d.getMonth()+1)+'/'+(''+d.getFullYear()).slice(2);}
function renderEnv(){
 var box=$('envbox');if(!box)return;
 var d;try{d=JSON.parse(window.App&&App.historialJson?App.historialJson():'{}')}catch(e){d={}}
 var HI=d.hist||[],pn=d.pendn||0,pd=d.penddias||0;
 var pendTxt=T('envpend').replace('{n}',pn).replace('{d}',pd);
 if(!HI.length){box.innerHTML='<p class="nota">'+T('envvacio')+'</p><p class="nota">'+pendTxt+'</p>';return}
 var W=680,Hh=240,mL=58,mR=16,mT=18,mB=34;
 var t0=HI[0].t,t1=HI[HI.length-1].t;if(t1<=t0)t1=t0+86400000;
 var ss=HI.map(function(p){return p.soh});
 var ylo=Math.floor(Math.min.apply(null,ss)-1),yhi=Math.ceil(Math.max(Math.max.apply(null,ss)+0.5,100.5));if(yhi-ylo<3)ylo=yhi-3;
 function X(t){return mL+(W-mL-mR)*(t-t0)/(t1-t0)}
 function Y(s){return mT+(Hh-mT-mB)*(1-(s-ylo)/(yhi-ylo))}
 var svg='<svg viewBox="0 0 '+W+' '+Hh+'" width="100%" style="max-width:100%;display:block">';
 for(var g=0;g<=3;g++){var yy=ylo+(yhi-ylo)*g/3,py=Y(yy);svg+='<line x1="'+mL+'" y1="'+py.toFixed(1)+'" x2="'+(W-mR)+'" y2="'+py.toFixed(1)+'" stroke="#2a3a40" stroke-width="1"/><text x="'+(mL-8)+'" y="'+(py+4).toFixed(1)+'" fill="#8a9ba0" font-size="13" text-anchor="end">'+yy.toFixed(0)+'%</text>'}
 var pts=HI.map(function(p){return X(p.t).toFixed(1)+','+Y(p.soh).toFixed(1)}).join(' ');
 svg+='<polyline points="'+pts+'" fill="none" stroke="#16c764" stroke-width="3" stroke-linejoin="round" stroke-linecap="round"/>';
 HI.forEach(function(p){svg+='<circle cx="'+X(p.t).toFixed(1)+'" cy="'+Y(p.soh).toFixed(1)+'" r="4.5" fill="#16c764"/>'});
 svg+='<text x="'+mL+'" y="'+(Hh-10)+'" fill="#8a9ba0" font-size="13">'+fechaH(t0)+'</text>';
 if(HI.length>1)svg+='<text x="'+(W-mR)+'" y="'+(Hh-10)+'" fill="#8a9ba0" font-size="13" text-anchor="end">'+fechaH(t1)+'</text>';
 svg+='</svg>';
 var res='';
 if(d.resumen){var r=d.resumen;
  if(r.perdido>0.3){res=T('envperd').replace('{p}',(+r.perdido).toFixed(1)).replace('{d}',r.dias);if(r.ritmoAnual!=null&&!isNaN(r.ritmoAnual))res+=' '+T('envritmo').replace('{r}',(+r.ritmoAnual).toFixed(1))}
  else res=T('envsinperd');
 }else res=T('envpocos');
 var dst='',wd=HI.filter(function(p){return p.delta!=null});
 if(wd.length>=2)dst='<p class="nota">'+T('envcel').replace('{a}',wd[0].delta).replace('{b}',wd[wd.length-1].delta)+'</p>';
 box.innerHTML=svg+'<p class="envres" style="font-size:1.05rem;font-weight:600;margin:.6rem 0 .3rem">'+res+'</p>'+dst+'<p class="nota">'+pendTxt+'</p>';
}
window.atras=function(){if(pag==='res')return 0;pag='res';abierto={};pagina();datos();scrollTo(0,0);return 1};
// Tamaño de letra según la pantalla: en el coche todo crece en proporción y el resumen cabe entero.
function medida(){var w=innerWidth,h=innerHeight,car=w>=900&&h>=480&&w>h*1.2;
 document.documentElement.className=(noche?'noche ':'')+(car?'car':'');
 document.documentElement.style.fontSize=(car?Math.max(15,Math.min(h/34,w/63)):w>=700?18:16)+'px'}
function toca(id,z){$(id).onclick=function(e){var b=e.target;while(b&&b!==this&&!b.getAttribute('data-k'))b=b.parentNode;if(!b||b===this)return;var k=b.getAttribute('data-k');abierto[z]=abierto[z]===k?null:k;datos();var n=$(id).querySelector('[data-k='+k+']');if(n)n.focus()}}
toca('tar','t');toca('tce','t');['lb','lc','lt'].forEach(function(i){toca(i,'f')});
$('bL').onclick=function(){arranca(false)};$('bS').onclick=function(){arranca(true)};$('bP').onclick=function(){if(window.App)App.parar()};
$('bE').onclick=function(){if(window.App)App.exportar(informe())};$('bDx').onclick=diagnostico;$('bD').onclick=ejemplo;$('sel').onchange=grafica;window.onresize=function(){medida();grafica();sistema()};
[].forEach.call(document.querySelectorAll('[data-u]'),function(b){b.onclick=function(){if(window.App)App.abrir(b.getAttribute('data-u'))}});
$('bSdk').onclick=function(){if(!window.App)return;$('sdkr').textContent='…';setTimeout(function(){$('sdkr').textContent=App.exportarSdk()},30)};
$('bUp').onclick=function(){if(!window.App){$('upr').textContent=T('upbusca');return}$('bUp').disabled=true;$('bUpD').hidden=true;$('upr').textContent=T('upbusca');App.buscaActualiza()};
function btItem(n,m,tipo){return '<button class="btdev" data-m="'+m+'" data-tipo="'+tipo+'" data-n="'+(n||'').replace(/"/g,'')+'"><span class="bn">'+(n||m)+'</span><span class="bchip '+(tipo==='ble'?'cble':'cspp')+'">'+(tipo==='ble'?T('tipoBle'):T('tipoSpp'))+'</span><span class="bmac">'+m+'</span></button>'}
function buscaAdaptadores(){if(!window.App){$('obdst').textContent=T('sinapp');return}$('obddev').textContent='';var macs={};var html='';try{JSON.parse(App.dispositivosBt()).forEach(function(d){if(!macs[d.m]){macs[d.m]=1;html+=btItem(d.n,d.m,'spp')}})}catch(e){}$('btlist').innerHTML=html;$('btlist')._macs=macs;$('obdst').textContent=T('buscando');if(App.buscaBle)App.buscaBle()}
$('bBt').onclick=buscaAdaptadores;
function pintaUlt(){var b=$('bUlt');if(!b)return;var s=(window.App&&App.ultObd)?App.ultObd():'';if(!s){b.hidden=true;return}var p=s.split(';');b.textContent=T('obdult').replace('{n}',p[2]||p[0]);b.hidden=false;b.onclick=function(){BT={m:p[0],tipo:p[1]||'spp',n:p[2]||p[0]};OB={};$('obdtar').innerHTML='';$('obdcel').innerHTML='';$('obdls').innerHTML='';$('obdlog').textContent='';$('obdst').textContent=T('conectandoBt');if(window.App)App.leeObd(BT.m,BT.tipo)}}
$('btlist').onclick=function(e){var b=e.target.closest?e.target.closest('.btdev'):null;if(!b)return;BT={m:b.getAttribute('data-m'),n:b.getAttribute('data-n'),tipo:b.getAttribute('data-tipo')};$('obddev').textContent=T('elegido')+': '+BT.n+' ('+(BT.tipo==='ble'?T('tipoBle'):T('tipoSpp'))+')';$('bObd').disabled=false;if($('bCel'))$('bCel').disabled=false;if(window.App&&App.ponUltObd)App.ponUltObd(BT.m+';'+BT.tipo+';'+(BT.n||''));pintaUlt();[].forEach.call($('btlist').children,function(x){x.style.outline=x===b?'2px solid var(--a,#00b3a4)':''})};
$('bObd').onclick=function(){if(!window.App||!BT)return;OB={};$('obdtar').innerHTML='';$('obdcel').innerHTML='';$('obdls').innerHTML='';$('obdlog').textContent='';$('obdst').textContent=T('conectandoBt');App.leeObd(BT.m,BT.tipo||'spp')};
if($('bCel'))$('bCel').onclick=function(){if(!window.App||!BT||!App.escaneaCeldas)return;$('obdlog').textContent='';$('obdst').textContent=T('conectandoBt');App.escaneaCeldas(BT.m,BT.tipo||'spp')};
if($('bDesc'))$('bDesc').onclick=function(){if(window.App&&App.desconectaObd)App.desconectaObd()};
if($('bPara'))$('bPara').onclick=function(){if(window.App&&App.paraObd)App.paraObd()};
$('bUpI').onclick=function(){if(!window.App||!UP||!UP.apk)return;$('upr').textContent=T('instbaja');App.instalaActualiza(UP.apk)};
$('bUpD').onclick=function(){if(!window.App||!UP||!UP.apk)return;$('bUpD').disabled=true;$('upr').textContent=T('upbajando');var nom='LeapBat-SOH-v'+UP.vn+'.apk';App.descargaActualiza(UP.apk,nom)};
if($('bFile'))$('bFile').onclick=function(){if(window.App&&App.elegirApk){$('upr').textContent=T('instelige');App.elegirApk()}else{$('upr').textContent=T('upbusca')}};
if($('updav'))$('updav').onclick=function(){ir('ac');var s=$('upr');if(s&&s.scrollIntoView)s.scrollIntoView({block:'center'})};
if($('bClas'))$('bClas').onclick=function(){if(window.App&&App.buscaClassic){$('obdst').textContent=T('buscando');App.buscaClassic()}};
if($('bWifi'))$('bWifi').onclick=function(){var _w=$('wifirow');if(_w)_w.style.display='flex';var _wn=$('wifinota');if(_wn)_wn.style.display='block';if(window.App&&App.buscaWifi){$('obdlog').textContent='';$('obdst').textContent=T('wifibusca');App.buscaWifi()}else{$('obdst').textContent=T('sinapp')}};
if($('bWifiC'))$('bWifiC').onclick=function(){var ip=(($('wifiIp')&&$('wifiIp').value)||'').trim();if(!ip)return;if(ip.indexOf(':')<0)ip+=':35000';BT={m:ip,n:ip,tipo:'wifi'};OB={};$('obdtar').innerHTML='';$('obdcel').innerHTML='';$('obdls').innerHTML='';$('obdlog').textContent='';$('obdst').textContent=T('conectandoBt');if(window.App&&App.ponUltObd)App.ponUltObd(ip+';wifi;'+ip);if(window.App)App.leeObd(ip,'wifi')};
if($('bLogM'))$('bLogM').onclick=function(){if(window.App&&App.enviaRegistro)App.enviaRegistro(LOG.join('\n')||'(registro vacío)')};
if($('bLogS'))$('bLogS').onclick=function(){if(window.App&&App.comparteTexto)App.comparteTexto(LOG.join('\n')||'(registro vacío)')};
if($('bLogX'))$('bLogX').onclick=function(){LOG=[];var p=$('diag');if(p)p.textContent=''};
// ===== MODO AVANZADO / TERMINAL (administrador) =====
var adminOn=false;try{adminOn=localStorage.getItem('adminOn')==='1'}catch(_){}
var ADLOG=[];
var ADRAP=['ATZ','ATE0','ATSP6','ATSP7','ATSH7DF','ATSH722','ATSH720','ATSH7E5','0100','015B','0146','1003','3E00','2201F2','22015B','ATMA'];
var ADBARFULL=['ATZ','ATE0','ATL0','ATS1','ATH1','ATAT1','ATSTFF','ATSP6','ATSH7DF','0100','0120','0140','0160','0180','01A0','01C0','01E0','0101','0104','0105','010C','010D','0111','011F','0121','0131','0142','0146','015B','015C','0162','0165','0166','0168','0900','0902','0904','0906','0908','090A','090B','090C','090D','ATSH722','2201F2','2201F1','2201FE','2201A1','2201A2','2201A5','2201A6','2201EE','2201EF','2201B2','2201F5','2201F6','2201F7','2201F8','2201F9','2201A3','2201A4','2201C0','2201DD','ATSH722','22F190','22F18C','22F187','22F188','22F189','22F18A','22F18B','22F191','22F192','22F193','22F194','22F195','22F197','22F19E','22F1A0','22F1A1','22F1A2','22F180','22F186','ATSH722','2201A0','2201A1','2201A2','2201A3','2201A4','2201A5','2201A6','2201A7','2201A8','2201A9','2201AA','2201AB','2201AC','2201AD','2201AE','2201AF','2201B0','2201B1','2201B2','2201B3','2201B4','2201B5','2201B6','2201B7','2201B8','2201B9','2201BA','2201BB','2201BC','2201BD','2201BE','2201BF','2201C0','2201C1','2201C2','2201C3','2201C4','2201C5','2201C6','2201C7','2201C8','2201C9','2201CA','2201CB','2201CC','2201CD','2201CE','2201CF','2201D0','2201D1','2201D2','2201D3','2201D4','2201D5','2201D6','2201D7','2201D8','2201D9','2201DA','2201DB','2201DC','2201DD','2201DE','2201DF','2201E0','2201E1','2201E2','2201E3','2201E4','2201E5','2201E6','2201E7','2201E8','2201E9','2201EA','2201EB','2201EC','2201ED','2201EE','2201EF','2201F0','2201F1','2201F2','2201F3','2201F4','2201F5','2201F6','2201F7','2201F8','2201F9','2201FA','2201FB','2201FC','2201FD','2201FE','2201FF','ATSH722','22023F','220220','220221','220222','220223','220224','220225','220226','220227','220228','220229','22022A','22022B','22022C','22022D','22022E','22022F','220230','220231','220232','220233','220234','220235','220236','220237','220238','220239','22023A','22023B','22023C','22023D','22023E','22023F','220240','220241','220242','220243','220244','220245','220246','220247','220248','220249','22024A','22024B','22024C','22024D','22024E','22024F','ATSH722','1001','2201F2','1002','2201F2','1003','2201F2','2701','2703','2705','2709','2711','ATSH7DF','2201F2','22015B','2201F1','ATSH7E0','2201F2','ATSH7E1','2201F2','ATSH7E2','2201F2','ATSH7E3','2201F2','ATSH7E4','2201F2','ATSH7E5','2201F2','ATSH7E6','2201F2','ATSH7E7','2201F2','ATSH720','2201F2','ATSH721','2201F2','ATSH723','2201F2','ATSH724','2201F2','ATSH726','2201F2','ATSH730','2201F2','ATSH740','2201F2','ATSH760','2201F2','ATSH784','2201F2','ATSH7A5','2201F2','ATSH7B5','2201F2','ATSH7C5','2201F2','ATSH7D5','2201F2','ATSP7','ATCAF1','ATSH18DB33F1','2201F2','22015B','ATSP6','03','07','0A','ATSH7DF'];
var ADBAR=['ATZ','ATE0','ATL0','ATS1','ATH1','ATSP6','0100','0120','0140','0160','0180','01A0','01C0','01E0','0101','0105','010C','010D','0111','011F','0121','0131','0142','0146','015B','015C','0165','0166','0900','0902','0904','090A','ATSH7E0','1003','22015B','2201F2','2201F5','2201A3','ATSH722','1003','2201F2','2201F5','2201F6','2201F7','2201F8','2201F9','2201A3','2201A4','2201C0','2201DD','2201F1','2201FE','2201A1','2201A2','2201A5','2201A6','2201EE','2201EF','2201B2','ATSH720','1003','22022A','ATSH784','1003','2201F2',
'0906','0908','090B','090C','090D',
'ATSH722','1001','2201F2','1002','2201F2','1003','2201F2','2701','2703','2705','2709',
'ATSH7DF','2201F2','22015B','2201F1',
'ATSH7E1','2201F2','ATSH7E2','2201F2','ATSH7E3','2201F2','ATSH7E6','2201F2','ATSH7E7','2201F2','ATSH726','2201F2','ATSH730','2201F2','ATSH740','2201F2','ATSH760','2201F2',
'ATSP7','ATCAF1','ATSH18DB33F1','2201F2','22015B','ATSP6',
'03','ATSH7DF'].join('\n');
function admPinta(){var p=$('adLog');if(p){p.textContent=ADLOG.join('\n');p.scrollTop=p.scrollHeight}}
function admAdd(l){ADLOG.push(l);if(ADLOG.length>4000)ADLOG.shift();admPinta()}
function admTerm(e){if(e.cmd)admAdd('> '+e.cmd);admAdd((e.resp||'')+(e.ms?'   ('+e.ms+' ms)':''))}
function admBusy(on){var s=$('adStop');if(s)s.hidden=!on;['adBar','adEspia','adSend','adRun','adRemoto'].forEach(function(id){var b=$(id);if(b){b.disabled=on;b.style.opacity=on?.5:1}})}
function admTermFin(e){admAdd('\u2014 '+T('admfin')+(e&&e.n?' ('+e.n+')':'')+' \u2014\n');admBusy(false)}
function admRun(txt){if(Array.isArray(txt))txt=txt.join('\n');if(!txt||!window.App||!App.terminalLista)return;admAdd('\u25b6 '+hora(Date.now()));admBusy(true);App.terminalLista(txt)}
function admNavBtn(){if(!$('navAd')){var b=document.createElement('button');b.id='navAd';b.setAttribute('data-p','ad');b.textContent='\u2699';$('nav').appendChild(b)}}
function admUnlock(){adminOn=true;try{localStorage.setItem('adminOn','1')}catch(_){}admNavBtn();pag='ad';pagina();datos();if($('nonav'))$('nonav').textContent=T('admok')}
(function(){
 if($('adRap')){$('adRap').innerHTML=ADRAP.map(function(c){return '<button class="adq" data-c="'+c+'" style="font-size:.85rem;padding:.35rem .6rem">'+c+'</button>'}).join('');$('adRap').onclick=function(e){var c=e.target.getAttribute('data-c');if(c)admRun(c)}}
 if($('adBar'))$('adBar').onclick=function(){admRun(ADBARFULL)};
 if($('adEspia'))$('adEspia').onclick=function(){if(window.App&&App.terminalEspia){admAdd('\u25b6 '+T('admespia')+' '+hora(Date.now()));admBusy(true);App.terminalEspia(30,'ATSP6')}};
 if($('adStop'))$('adStop').onclick=function(){if(window.App&&App.terminalParar)App.terminalParar()};
 if($('adSend'))$('adSend').onclick=function(){var v=$('adCmd').value.trim();if(v){admRun(v);$('adCmd').value=''}};
 if($('adCmd'))$('adCmd').addEventListener('keydown',function(e){if(e.key==='Enter'){e.preventDefault();if($('adSend').onclick)$('adSend').onclick()}});
 if($('adRun'))$('adRun').onclick=function(){admRun($('adList').value)};
 if($('adRemoto'))$('adRemoto').onclick=function(){if(!window.App||!App.barridoRemoto)return;admAdd('\u2026 '+T('admremoto'));var txt='';try{txt=App.barridoRemoto()}catch(_){}if(txt&&txt.indexOf('22F190')>=0){admRun(txt)}else{admAdd(T('admremotono'));admRun(ADBARFULL)}};
 if($('adShare'))$('adShare').onclick=function(){if(window.App&&App.comparteTexto)App.comparteTexto(ADLOG.join('\n')||'(vacio)')};
 if($('adClr'))$('adClr').onclick=function(){ADLOG=[];admPinta();var el=$('adUrl');if(el)el.style.display='none'};
 if($('adLink'))$('adLink').onclick=function(){if(!window.App||!App.subeLog){admAdd(T('admenlaceno'));return}admAdd('\u2026 '+T('admsubiendo'));var u='';try{u=App.subeLog(ADLOG.join('\n')||'(vacio)')}catch(_){}var el=$('adUrl');if(u){if(el){el.textContent=u;el.style.display='block';el.onclick=function(){try{window.open(u,'_blank')}catch(_){}}}admAdd(T('admenlace')+' '+u)}else{admAdd(T('admenlaceno'))}};
 if(adminOn)admNavBtn();
 var taps=0,last=0,v=$('ver');if(v)v.addEventListener('click',function(){var n=Date.now();if(n-last>2500)taps=0;last=n;if(++taps>=7){taps=0;admUnlock()}});
})();
setTimeout(function(){if(window.App&&App.buscaActualiza){try{App.buscaActualiza()}catch(e){}}},1500);
setTimeout(function(){if(window.App&&App.autoConecta&&!corriendo){try{App.autoConecta()}catch(e){}}},1800);
function ir(p){pag=p;abierto={};pagina();datos();scrollTo(0,0)}
$('bC').onclick=function(){ir('mo')};$('bO').onclick=function(){ir('res')};
$('mMod').onclick=function(e){var m=e.target.getAttribute('data-m');if(m===null)return;if(m!==MOD)BAT_KWH='';MOD=m;guarda();if(!$('secBat').hidden)$('secBat').scrollIntoView({block:'nearest'})};
$('mBat').onclick=function(e){var b=e.target.getAttribute('data-b');if(b===null)return;BAT_KWH=b;guarda()};
(function(){if(window.App){var gu=(App.coche()||'').split(';');MOD=gu[0]==='?'||GAMA[gu[0]]?gu[0]:'';BAT_KWH=(gu[1]||'').replace('-4','');temaModo=App.temaModo?App.temaModo():'auto';noche=App.nocheActiva?App.nocheActiva():(App.tema?App.tema():false)}var i=window.App?App.idioma():navigator.language.slice(0,2);lang=TXT[i]?i:'en';pinta()})();
