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

/* Offline Cartosat map under every module map.
   Every module page loads this file before Leaflet, so when Leaflet arrives (window.L is set) each map
   it makes gets the Cartosat-1 imagery of the reserve (2005–07, 2.5 m, from the RoFR site) as the bottom
   layer. The ATR-DBMS Android app has these tiles built in, so in the app it is always there (no data used)
   and shows wherever the module's own map has no tile, e.g. with no internet. In a browser it is added
   only while offline. Pages that already show Cartosat themselves (RoFR) are left alone. */
(function(){
  var URL='https://atrdbms.github.io/atr-rofr/cartosat/{z}/{x}/{y}.webp';
  function hook(L){
    if(!L||!L.Map||!L.tileLayer||L.__atrCarto)return;L.__atrCarto=true;
    L.Map.addInitHook(function(){
      var map=this,mine=null;
      function other(){var f=false;map.eachLayer(function(l){if(l!==mine&&l._url&&l._url.indexOf('/cartosat/')>=0)f=true;});return f;}
      function update(){
        var want=(window.ATRApp||!navigator.onLine)&&!other();
        if(want&&!mine){
          mine=L.tileLayer(URL,{zIndex:0,maxZoom:22,minNativeZoom:9,maxNativeZoom:15,
            bounds:L.latLngBounds([[15.76,77.76],[17.11,79.48]]),attribution:'Cartosat-1 © ISRO/NRSC'});
          mine.addTo(map);
        }else if(!want&&mine){var m=mine;mine=null;map.removeLayer(m);}
      }
      map.on('layeradd layerremove',function(e){if(e.layer!==mine&&e.layer._url)setTimeout(update,0);});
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
