// runs the real LoginLog.gs on in-memory sheets
const fs=require('fs'),vm=require('vm'),crypto=require('crypto');
module.exports=function(emp,cat,users){
  const mk=(name,rows)=>{const sh={name,rows,
    getLastRow:()=>rows.length,getLastColumn:()=>rows[0].length,getMaxRows:()=>1000,getMaxColumns:()=>30,insertColumnsAfter(){},insertColumnAfter(){},insertRowAfter(){},setFrozenRows(){},
    appendRow:r=>rows.push(r.map(String)),
    getDataRange:()=>sh.getRange(1,1,rows.length,rows[0].length),
    getRange(r,c,h=1,w=1){if(typeof r==='string')return {setFontWeight(){}};const g={
      getValues:()=>Array.from({length:h},(_,i)=>Array.from({length:w},(_,j)=>(rows[r-1+i]||[])[c-1+j]??'')),
      getDisplayValues:()=>g.getValues().map(x=>x.map(String)),getValue:()=>g.getValues()[0][0],
      setValues(v){v.forEach((x,i)=>{const R=rows[r-1+i]=rows[r-1+i]||[];x.forEach((y,j)=>{while(R.length<c-1+j)R.push('');R[c-1+j]=typeof y==='string'?y.replace(/^'/,''):y;});});return g;},
      setValue(v){return g.setValues([[v]]);},setFontWeight:()=>g,setNumberFormat:()=>g};return g;}};return sh;};
  const db={'employee data':mk('e',emp),'categries':mk('c',cat)};
  const log={'Login log':mk('l',[['Date','Time','Email','Name','Designation','Mobile','Event','Platform','Browser / device','Phone model','Android version']]),
    'Users':mk('u',[['Email','Name','Designation','Mobile','Verified on','Last login','Logins','Token (hashed)','Phone model','Android version','Check'],...(users||[])])};
  const cache={},mails=[];
  const ctx={console,JSON,Logger:console,MailApp:{sendEmail:m=>mails.push(m)},
    CacheService:{getScriptCache:()=>({get:k=>cache[k]??null,put:(k,v)=>cache[k]=v,remove:k=>delete cache[k]})},
    LockService:{getScriptLock:()=>({waitLock(){},releaseLock(){}})},
    PropertiesService:{getScriptProperties:()=>({getProperty:()=>'LOG',setProperty(){}})},
    SpreadsheetApp:{flush(){},openById:id=>({getSheetByName:n=>(id==='LOG'?log:db)[n]||null})},
    Utilities:{getUuid:()=>crypto.randomUUID(),formatDate:(d,z,f)=>f[0]==='H'?'10:00:00':f.length>10?'26-12-2026 10:00:00':'26-12-2026',DigestAlgorithm:{},computeDigest:(a,s)=>[...crypto.createHash('sha256').update(s).digest()]},
    ContentService:{MimeType:{},createTextOutput:t=>({setMimeType:()=>t})}};
  vm.createContext(ctx);vm.runInContext(fs.readFileSync(__dirname+'/../../apps-script/LoginLog.gs','utf8'),ctx);
  const post=b=>JSON.parse(ctx.doPost({postData:{contents:JSON.stringify(b)}}));
  return {post,db,log,cache,otp:()=>/code: (\d+)/.exec(mails.at(-1).subject)[1]};
};
