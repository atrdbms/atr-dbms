/* Which area each member of staff may see in the modules.
   The dashboard (index.html) loads this file. It finds the signed-in person in the Employee Database, works out the
   beats of the regular post and of every additional charge, and saves them on the device ("atrScope" and
   "atrScopeGeo"). assets/atr-guard.js reads them on every module page as window.ATRScope.

   beat officer = the beat; section officer = all beats of the section; range officer = the range; divisional officer =
   the division; Admin, Field Director, DFO, GIS Analysis, circle and district office, Flying Squad and Strike Force =
   every beat; basecamp watcher = the beat the camp stands in; other staff = the smallest area they are posted to.
   Places of additional incharge are added. A blank or unknown place falls back to the next larger one.
   Switch: "areaAccess" in app-config.json. on:false = everyone sees everything; unknown:"all" = people who are not in
   the Employee Database see everything ("none" = nothing). */
(function(root){
  var CAMPS='https://docs.google.com/spreadsheets/d/1sFS9bRkFnqrS4IPnY9_iSrOwjoUwXeNBJxYrRMW4dCU/gviz/tq?tqx=out:csv&headers=1&gid=1507566460';
  var str=function(v){return String(v==null?'':v);};
  // the same rule as BeatMap.key in the app: "Bollaram Beat" = "BOLLARAM"
  var key=function(s){return str(s).toUpperCase().replace(/\b(BEAT|SECTION|RANGE|DIVISION)\b/g,'').replace(/[^A-Z0-9]/g,'');};
  var letters=function(s){return str(s).toUpperCase().replace(/[^A-Z]/g,'');};
  var isAdmin=function(s){return str(s).trim().toLowerCase()==='admin';};
  var isWatcher=function(p){return /^(BASE)?(CAMP)?WATCHER$/.test(letters(p));};

  function level(post){
    var d=letters(post);
    if(isAdmin(post)||/^(FD|DFO|GISANALY.*)$/.test(d)||/FIELDDIRECTOR|DEPUTYDIRECTOR|DISTRICTFOREST/.test(d))return 'all';
    if(d==='FDO'||/DIVISIONALOFFICER/.test(d))return 'division';
    if(/^DY?RO$/.test(d)||/DEPUTYRANGE|SECTIONOFFICER/.test(d)||d==='FSO')return 'section';
    if(d==='FRO'||/RANGEOFFICER/.test(d))return 'range';
    return 'beat';
  }

  function inside(ring,x,y){
    var c=false;
    for(var i=0,j=ring.length-1;i<ring.length;j=i++){var a=ring[i],b=ring[j];
      if((a[1]>y)!==(b[1]>y)&&x<(b[0]-a[0])*(y-a[1])/(b[1]-a[1])+a[0])c=!c;}
    return c;
  }
  function polys(f){var g=f.geometry;return g.type==='Polygon'?[g.coordinates]:g.coordinates;}
  function beatAt(features,lat,lon){
    return features.find(function(f){return polys(f).some(function(p){return inside(p[0],lon,lat)&&!p.slice(1).some(function(h){return inside(h,lon,lat);});});});
  }

  var SIZES=['beat','section','range','division'];
  /* beats of a place, from size `from` upwards: the first size that is filled in and on the map */
  function beatsOf(features,at,from){
    for(var i=SIZES.indexOf(from);i<4;i++){
      if(!key(at[SIZES[i]]))continue;
      var hit=features.filter(function(f){
        for(var k=i;k<4;k++){var m=key(at[SIZES[k]]);if(m&&m!==key(f.properties[SIZES[k]]))return false;}
        return true;});
      if(hit.length)return {size:SIZES[i],name:str(at[SIZES[i]]).trim(),beats:hit};
    }
    return null;
  }

  /* "Forest Beat Officer" = "FBO"; '' for a post that is not one of these */
  function postKey(p){
    var d=letters(p),l=[['WATCHER',/WATCHER|WACHAR/],['FBO',/^FBO$|BEATOFFICER/],['DYRO',/^DY?RO$|DEPUTYRANGE/],['FSO',/^FSO$|SECTIONOFFICER/],
      ['FRO',/^FRO$|RANGEOFFICER/],['FDO',/^FDO$|DIVISIONALOFFICER/]].find(function(x){return x[1].test(d);});
    return l?l[0]:'';
  }
  /* "SURESH MYATHARI" = "M Suresh", "Swami" = "Swamy": at least one full word is the same, and every other word of the
     shorter name is the same word or its initial. A word or initial that does not fit = another person. */
  function sameName(a,b){
    var words=function(s){return str(s).toUpperCase().split(/[^A-Z]+/).filter(function(w){return w&&!/^(DR|SRI|SMT|MR|MRS)$/.test(w);})
      .map(function(w){return w.replace(/Y/g,'I').replace(/TH/g,'T').replace(/(.)\1+/g,'$1');});};
    var x=words(a),y=words(b),full=0;
    if(x.length>y.length){var t=x;x=y;y=t;}
    y=y.slice();
    return x.slice().sort(function(p,q){return q.length-p.length;}).every(function(w){
      var i=y.indexOf(w);
      if(i>=0){if(w.length>3)full++;}
      else i=y.findIndex(function(v){return (w.length===1||v.length===1)&&v[0]===w[0];});
      if(i<0)return false;
      y.splice(i,1);return true;})&&full>0;
  }
  /* The one employee with this name; of two with the same name, the one with this post. When nobody has exactly this
     name: the only employee whose name is the same in its short or long form and whose post does not differ. */
  function find(employees,name,post){
    var n=letters(name),k=postKey(post);
    if(!n)return null;
    var hit=employees.filter(function(e){return letters(e.name)===n;});
    if(hit.length>1)hit=hit.filter(function(e){return letters(e.desig)===letters(post)||k&&postKey(e.desig)===k;});
    else if(!hit.length)hit=employees.filter(function(e){return sameName(name,e.name)&&(!k||postKey(e.desig)===k);});
    return hit.length===1?hit[0]:null;
  }

  /* the base camp list: [{key, place}], each camp placed by its position on the beat map, else by its written beat */
  var campKey=function(s){return key(s).replace(/(BASE)?CAMP$/,'');};
  function campList(features,csv){
    var out=[];
    str(csv).split(/\r?\n/).forEach(function(l){
      var x=l.replace(/^"/,'').split('","'),k=campKey(x[0]);
      if(x.length<8||!k||k==='NAME'||/^BASECAMPNAME$/.test(key(x[0]))||out.some(function(c){return c.key===k;}))return;
      var f=beatAt(features,parseFloat(x[6]),parseFloat(x[7]));
      out.push({key:k,place:f?f.properties:{division:x[1],range:x[2],section:x[3],beat:x[4]}});
    });
    return out;
  }

  var named=function(a){return a.name.replace(/\s+(beat|section|range|division)$/i,'')+' '+a.size;};

  /* {all, label} or {beats:[feature], label}; null = no area can be found for this person */
  function areaOf(e,features,camps){
    var office=[e.place,e.division,e.range].join(' ');
    if(level(e.desig)==='all'||/flying\s*squad|strike\s*force|circle\s*office|district\s*office/i.test(office))
      return {all:true,label:'all of Amrabad Tiger Reserve'};
    var at=e;
    if(isWatcher(e.desig)&&e.basecamp)at=(camps.find(function(c){return c.key===campKey(e.basecamp);})||{place:e}).place;
    var parts=[beatsOf(features,at,level(e.desig))];
    (e.additional||[]).forEach(function(a){var x=beatsOf(features,a,'beat');if(x)x.extra=true;parts.push(x);});
    parts=parts.filter(Boolean);
    if(!parts.length)return null;
    var beats=[];
    parts.forEach(function(p){p.beats.forEach(function(b){if(beats.indexOf(b)<0)beats.push(b);});});
    return {beats:beats,label:parts.map(function(p){return named(p)+(p.extra?' (additional)':'');}).join(', ')};
  }

  /* An office login on the website, not a person: the office types the Designation in the Users tab of the Login Log
     as "Office: Lingal Range", "Office: Achampet Division, Amrabad Division" or "Office: Flying Squad" and leaves the Name blank, so that
     the count of registered staff ("Range wise" tab) leaves it out. Not read from app registrations,
     where people type their own name. */
  function officeOf(who,features){
    var m=/^web\|/.test(who.id)&&/^\s*office\s*:\s*(.+?)\s*$/i.exec(str(who.post));
    if(!m)return null;
    if(/^(flying\s*squad.*|circle|all)$/i.test(m[1]))return {all:true,label:'all of Amrabad Tiger Reserve'};
    var parts=m[1].split(/\s*,\s*/).map(function(t){
      var w=/^(.+?)\s+(range|division)$/i.exec(t),at={};
      if(!w)return null;
      at[w[2].toLowerCase()]=w[1];
      return beatsOf(features,at,w[2].toLowerCase());
    }).filter(Boolean);
    if(!parts.length)return null;
    return {beats:features.filter(function(f){return parts.some(function(p){return p.beats.indexOf(f)>=0;});}),label:parts.map(named).join(', ')};
  }

  /* fewer points for the copy kept on the device: about 15 m */
  function thin(ring){
    var T=.00014,keep=new Uint8Array(ring.length),st=[[0,ring.length-1]];keep[0]=keep[ring.length-1]=1;
    // a closed ring starts and ends in the same point: split it at the farthest point
    while(st.length){var s=st.pop(),a=ring[s[0]],b=ring[s[1]],dx=b[0]-a[0],dy=b[1]-a[1],L=dx*dx+dy*dy,far=0,at=-1;
      for(var i=s[0]+1;i<s[1];i++){var p=ring[i],t=L?Math.max(0,Math.min(1,((p[0]-a[0])*dx+(p[1]-a[1])*dy)/L)):0,
        d=Math.hypot(p[0]-a[0]-t*dx,p[1]-a[1]-t*dy);if(d>far){far=d;at=i;}}
      if(at>0&&far>T){keep[at]=1;st.push([s[0],at],[at,s[1]]);}}
    return ring.filter(function(p,i){return keep[i];}).map(function(p){return [+p[0].toFixed(5),+p[1].toFixed(5)];});
  }

  /* What is saved on the device. who = {id, name, post}: id tells one signed-in person from another. */
  function build(who,cfg,employees,features,campsCsv){
    cfg=cfg||{};
    var base={v:1,id:who.id,name:who.name,at:Date.now()};
    var all=function(label){return {scope:Object.assign(base,{state:'all',label:label}),geo:[]};};
    if(cfg.on===false)return all('');
    if(isAdmin(who.name)||isAdmin(who.post))return all('all of Amrabad Tiger Reserve');
    var camps=campList(features,campsCsv),e=find(employees,who.name,who.post),a=e?areaOf(e,features,camps):who.name?null:officeOf(who,features);
    if(!a)return cfg.unknown==='all'?all(''):{scope:Object.assign(base,{state:'unknown',found:!!e,label:''}),geo:[]};
    if(a.all)return all(a.label);
    var own=a.beats.map(function(f){return features.indexOf(f);});
    var mine=camps.filter(function(c){var x=beatsOf(features,c.place,'beat');return x&&x.size==='beat'&&x.beats.every(function(b){return a.beats.indexOf(b)>=0;});});
    return {scope:Object.assign(base,{state:'area',label:a.label,own:own,camps:mine.map(function(c){return c.key;}),
        beats:features.map(function(f){var p=f.properties;return [p.division,p.range,p.section,p.beat];})}),
      geo:[].concat.apply([],a.beats.map(function(f){return polys(f).map(function(p){return p.map(thin);});}))};
  }

  function read(){try{return JSON.parse(localStorage.getItem('atrScope')||'null');}catch(x){return null;}}
  function save(r){
    try{localStorage.setItem('atrScopeGeo',JSON.stringify(r.geo));}catch(x){try{localStorage.removeItem('atrScopeGeo');}catch(y){}}
    try{localStorage.setItem('atrScope',JSON.stringify(r.scope));}catch(x){}
  }
  function clear(){try{localStorage.removeItem('atrScope');localStorage.removeItem('atrScopeGeo');}catch(x){}}

  root.ATRScopeFinder={CAMPS:CAMPS,build:build,find:find,read:read,save:save,clear:clear,isAdmin:isAdmin};
})(typeof window==='undefined'?globalThis:window);
