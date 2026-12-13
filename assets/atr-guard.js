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
