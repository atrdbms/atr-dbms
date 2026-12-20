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
  if(ok){document.documentElement.style.visibility='';return;}
  document.documentElement.style.visibility='hidden';
  location.replace('https://atrdbms.github.io/atr-dbms/?next='+encodeURIComponent(location.href));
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
    {key:'/cartosat/',url:'https://atrdbms.github.io/atr-rofr/cartosat/{z}/{x}/{y}.webp',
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
