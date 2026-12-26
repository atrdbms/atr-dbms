/* ATR-DBMS login guard for the module sites on atrdbms.github.io.
   A module page loads this first, in <head>, right after a one-line script that hides the page.
   The page is shown only after the ATR-DBMS dashboard login (password or fingerprint) on this
   browser/phone within the last 12 hours; otherwise it goes to the dashboard login and comes
   back here after sign-in. This is light client-side protection: it stops someone opening a
   pasted link, but the sites and their data feeds are still public files. */
(function(){
  var H='4560a1ec86757265baa711c95a2d911304842b503efd7fb2f39192ad59486bca'; // same as DASH_HASH in index.html
  var ok=false;
  if(window.ATRApp){
    // ATR-DBMS Android app: valid only for this app session (password or fingerprint since the app opened),
    // so each app launch asks for the fingerprint again.
    try{ok=sessionStorage.getItem('atrDbmsSess')===H;}catch(e){}
  }else{
    try{var v=JSON.parse(localStorage.getItem('atrDbmsAuth')||'null');ok=!!(v&&v.h===H&&v.exp>Date.now());}catch(e){}
  }
  // Signed in: the dashboard has also saved which area this person may see. If not, it is asked once, not again and
  // again: a dashboard that cannot save it (old offline copy) must not send the person round in circles.
  var saved=true;
  if(ok)try{
    saved=!!localStorage.getItem('atrScope')||Date.now()-(+sessionStorage.getItem('atrScopeAsked')||0)<30000;
    if(!saved)sessionStorage.setItem('atrScopeAsked',Date.now());
  }catch(e){}
  if(ok&&saved){document.documentElement.style.visibility='';return;}
  document.documentElement.style.visibility='hidden';
  location.replace('https://atrdbms.github.io/atr-dbms/?area=1&next='+encodeURIComponent(location.href));
})();

/* Only the officer's own area: window.ATRScope.
   The dashboard saves the person's beats (assets/atr-scope.js). A module page passes its records through
     ATRScope.filter(list)            records with division/div, range/rng, section/sec, beat, basecamp, lat, lon (any letter case)
     ATRScope.filter(list, toPlace)   toPlace(record) gives such an object
     ATRScope.covers(place)           one record
   and nothing else changes in the page. A record is placed by its beat. Without a beat, or with one that is not on the
   beat map, by its position, else by its section, range or division: these are shown only to someone who has the whole of it.
   This limits what the pages show. The sheets behind them are not made private by it. */
(function(){
  var S=null,geo=[];
  try{S=JSON.parse(localStorage.getItem('atrScope')||'null');}catch(e){}
  if(S&&S.state==='area')try{geo=JSON.parse(localStorage.getItem('atrScopeGeo')||'[]')||[];}catch(e){}
  S=S||{state:'offline'};
  var all=S.state==='all',area=S.state==='area';
  function key(s){return String(s==null?'':s).toUpperCase().replace(/\b(BEAT|SECTION|RANGE|DIVISION)\b/g,'').replace(/[^A-Z0-9]/g,'');}
  var camps=area&&S.camps||[];
  var beats=(area?S.beats:[]).map(function(b,i){return {division:key(b[0]),range:key(b[1]),section:key(b[2]),beat:key(b[3]),own:S.own.indexOf(i)>=0};});
  var NAMES={division:['division','div'],range:['range','rng'],section:['section','sec'],beat:['beat'],basecamp:['basecamp'],lat:['lat','latitude','latn'],lon:['lon','lng','longitude','long','lngn']};
  function place(o){
    if(!o)return {};
    var low={},k;for(k in o){var l=k.toLowerCase();if(low[l]===undefined)low[l]=o[k];}
    var out={};
    for(k in NAMES)for(var i=0;i<NAMES[k].length;i++){var v=low[NAMES[k][i]];if(v!==undefined&&v!==null&&v!==''){out[k]=v;break;}}
    return out;
  }
  function near(a,b){   // spelt a little differently: at most 2 letters
    if(Math.abs(a.length-b.length)>2)return false;
    var d=[],i,j;for(i=0;i<=a.length;i++)d[i]=[i];for(j=1;j<=b.length;j++)d[0][j]=j;
    for(i=1;i<=a.length;i++)for(j=1;j<=b.length;j++)d[i][j]=Math.min(d[i-1][j]+1,d[i][j-1]+1,d[i-1][j-1]+(a[i-1]===b[j-1]?0:1));
    return d[a.length][b.length]<=2;
  }
  function narrow(list,size,name){if(!name||list.length<2)return list;var n=list.filter(function(b){return b[size]===name;});return n.length?n:list;}
  function inRing(r,x,y){var c=false;for(var i=0,j=r.length-1;i<r.length;j=i++)if((r[i][1]>y)!==(r[j][1]>y)&&x<(r[j][0]-r[i][0])*(y-r[i][1])/(r[j][1]-r[i][1])+r[i][0])c=!c;return c;}
  function hasPoint(lat,lon){
    if(all)return true;
    lat=parseFloat(lat);lon=parseFloat(lon);
    return lat>0&&lon>0&&geo.some(function(p){return inRing(p[0],lon,lat)&&!p.slice(1).some(function(h){return inRing(h,lon,lat);});});
  }
  var memo={};
  function byName(d,r,s,b){   // true, false, or null when the beat is blank or not on the map
    if(!b)return null;
    var hit=beats.filter(function(x){return x.beat===b;});
    if(!hit.length&&b.length>5){
      hit=beats.filter(function(x){return x.range===r&&x.beat.length>5&&near(x.beat,b);});
      if(hit.length!==1)hit=[];
    }
    if(!hit.length)return null;
    hit=narrow(narrow(narrow(hit,'range',r),'section',s),'division',d);
    return hit.some(function(x){return x.own;});
  }
  function covers(o){
    if(all)return true;
    if(!area)return false;
    var p=place(o);
    if(p.basecamp&&camps.indexOf(key(p.basecamp).replace(/(BASE)?CAMP$/,''))>=0)return true;   // staff posted to a basecamp in this area
    var d=key(p.division),r=key(p.range),s=key(p.section),b=key(p.beat),k=[d,r,s,b].join('|');
    if(!(k in memo))memo[k]=byName(d,r,s,b);
    if(memo[k]!==null)return memo[k];
    if(parseFloat(p.lat)>0&&parseFloat(p.lon)>0)return hasPoint(p.lat,p.lon);
    // no beat and no position: only for the officer of the whole section, range or division it names
    var sizes=[['section',s],['range',r],['division',d]];
    for(var i=0;i<3;i++){
      if(!sizes[i][1])continue;
      var in_=beats.filter(function(x){return x[sizes[i][0]]===sizes[i][1];});
      if(i===0)in_=narrow(in_,'range',r);
      if(in_.length)return in_.every(function(x){return x.own;});
    }
    return false;
  }
  window.ATRScope={state:S.state,all:all,label:S.label||'',covers:covers,hasPoint:hasPoint,
    filter:function(list,toPlace){return all||!list?list:list.filter(function(x){return covers(toPlace?toPlace(x):x);});},
    // names of the officer's own beats, for lists: [{division,range,section,beat}]; null = every beat
    beats:all?null:area?S.own.map(function(i){var b=S.beats[i];return {division:b[0],range:b[1],section:b[2],beat:b[3]};}):[]};
  if(all)return;

  function el(tag,css,text){var e=document.createElement(tag);e.style.cssText=css;if(text)e.textContent=text;return e;}
  function show(){
    var font='font:600 14px/1.45 system-ui,sans-serif;';
    if(area){   // a small note that goes away by itself
      var n=el('div',font+'position:fixed;left:50%;bottom:calc(14px + env(safe-area-inset-bottom));transform:translateX(-50%);z-index:99999;width:max-content;max-width:min(92vw,560px);box-sizing:border-box;'+
        'background:#0e3b29;color:#fff;padding:9px 16px;border-radius:18px;box-shadow:0 3px 14px #0006;cursor:pointer','Showing only your area: '+S.label);
      n.id='atrScopeNote';n.setAttribute('role','status');n.onclick=function(){n.remove();};document.body.appendChild(n);setTimeout(function(){n.remove();},7000);
      return;
    }
    var bg=el('div',font+'position:fixed;inset:0;z-index:99999;background:#0e3b29f2;display:grid;place-items:center;padding:20px'),
      box=el('div','background:#fff;color:#13201a;border-radius:14px;padding:22px;max-width:440px;font-weight:400;font-size:16px');
    bg.id='atrScopeStop';
    box.appendChild(el('b','display:block;font-size:19px;margin-bottom:8px',S.state==='offline'?'Your area is not known yet':S.found?'Your posting is not on the beat map':'Your name is not in the Employee Database'));
    box.appendChild(el('div','margin-bottom:16px',S.state==='offline'?'Connect to the internet and open the ATR-DBMS dashboard once, so that your posting is read from the Employee Database.'+(window.ATRApp?' If this message stays, update the ATR-DBMS app.':''):
      (S.name?'You are registered as '+S.name+'. ':'')+'This module shows each officer only their own beat, section, range or division. Ask the office to '+(S.found?'correct your place of working':'add your name')+' in the Employee Database, then open the dashboard again.'));
    var a=el('a','display:inline-block;background:#0e3b29;color:#fff;border-radius:9px;padding:10px 18px;text-decoration:none;font-weight:600','Open the dashboard');
    a.href='https://atrdbms.github.io/atr-dbms/';box.appendChild(a);bg.appendChild(box);document.body.appendChild(bg);
  }
  if(document.documentElement.style.visibility==='hidden')return;   // on the way to the login
  if(document.body)show();else document.addEventListener('DOMContentLoaded',show);
})();

/* Offline satellite map under every module map.
   Every module page loads this file before Leaflet, so when Leaflet arrives (window.L is set) each map it makes
   gets two bottom layers covering the whole reserve:
   - Sentinel-2 colour imagery (6 Feb 2025, 10 m, Copernicus, free and open), zoom 9-14, from assets/s2/;
   - Cartosat-1 (2005-07, 2.5 m, black & white, from the RoFR site) on top of it from zoom 15, where it is sharper.
   The ATR-DBMS Android app has both built in, so in the app they are always there (no data used) and show
   wherever the module's own map has no tile, e.g. with no internet. In a browser they are added only while
   offline. A layer the page already shows itself (RoFR's Cartosat) is not added twice. */
(function(){
  var LAYERS=[
    {key:'/atr-dbms/assets/s2/',url:'https://atrdbms.github.io/atr-dbms/assets/s2/{z}/{x}/{y}.webp',
     opt:{zIndex:-1,maxZoom:22,minNativeZoom:9,maxNativeZoom:14,attribution:'Contains modified Copernicus Sentinel data 2025'}},
    {key:'cartosat/',url:'https://atrdbms.github.io/atr-rofr/cartosat/{z}/{x}/{y}.webp',
     opt:{zIndex:0,minZoom:15,maxZoom:22,minNativeZoom:9,maxNativeZoom:15,attribution:'Cartosat-1 © ISRO/NRSC'}}];
  function hook(L){
    if(!L||!L.Map||!L.tileLayer||L.__atrOffline)return;L.__atrOffline=true;
    L.Map.addInitHook(function(){
      var map=this,mine={};
      function pageHas(k){var f=false;map.eachLayer(function(l){if(l!==mine[k]&&l._url&&l._url.indexOf(k)>=0)f=true;});return f;}
      function update(){
        var on=!!(window.ATRApp||!navigator.onLine);
        LAYERS.forEach(function(d){
          var want=on&&!pageHas(d.key);
          if(want&&!mine[d.key]){
            var o={bounds:L.latLngBounds([[15.76,77.76],[17.11,79.48]])};for(var k in d.opt)o[k]=d.opt[k];
            mine[d.key]=L.tileLayer(d.url,o);mine[d.key].__atrOwn=true;mine[d.key].addTo(map);
          }else if(!want&&mine[d.key]){var m=mine[d.key];mine[d.key]=null;map.removeLayer(m);}
        });
      }
      map.on('layeradd layerremove',function(e){if(!e.layer.__atrOwn&&e.layer._url)setTimeout(update,0);});
      window.addEventListener('online',update);window.addEventListener('offline',update);
      map.whenReady(function(){setTimeout(update,0);});
    });
  }
  if(window.L){hook(window.L);return;}
  var cur;
  try{
    Object.defineProperty(window,'L',{configurable:true,enumerable:true,
      get:function(){return cur;},set:function(v){cur=v;try{hook(v);}catch(e){}}});
  }catch(e){}
})();
