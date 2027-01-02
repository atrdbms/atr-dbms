(function(){if(window.__t)return;window.__t=1;const $=i=>document.getElementById(i);let size=0,got=0,bad=0;
window.XMLHttpRequest=function(){this.open=this.setRequestHeader=()=>{};this.send=b=>{const j=JSON.parse(b),r={ok:true};if(j.a=="start"){size=j.size;got=0;r.id="x"}else{const s=atob(j.data);if(j.start!==got)bad++;for(let k=0;k<s.length;k++){const i=j.start+k;if(s.charCodeAt(k)!==((i^(i>>8)^(i>>16))&255)){bad++;break}}got+=s.length;r.done=got>=size;r.name="x.zip"}this.responseText=JSON.stringify(r);setTimeout(()=>this.onload(),0)}};
$("navUpload").click();$("r_name").value="Test Name";$("r_des").value="FBO";$("r_save").click();$("u_key").value="k";
$("u_go").style.cssText="position:fixed;inset:0;z-index:99;width:100%;height:100%";
let last="";setInterval(()=>{const t=$("u_msg").textContent;if(t!==last&&/Saved to|stopped|empty|larger|password/.test(t)){last=t;console.log("ZIPT RESULT size="+size+" got="+got+" bad="+bad+" | "+t.slice(0,60)+" ... "+t.slice(-130))}},200);
console.log("ZIPT ready")})();
