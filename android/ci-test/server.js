const http=require('http'),fs=require('fs');
const H=['ID No','Category','Name','Designation','Employee ID','Mobile No','Scheme','EPF No','Place of working','Division','Range','Section','Beat','Basecamp','Circle','District','Photo','Date of joining present post','Additional incharge'];
const C=['Category','Designation','Place of working','Circle','District','Division','Range','Section','Beat','Basecamp'];
const emp=[H,['1','Regular','Testa Kumar','FBO','','9811111111','','','Range office','Achampet','Lingal','Lingal','Bollaram','','Amrabad','Nagarkurnool','','',''],
 ['2','Regular','Other Person','FRO','','','','','Range office','Achampet','Lingal','','','','Amrabad','Nagarkurnool','','','']];
const cat=[C,['Regular','FRO','Range office','Amrabad','Nagarkurnool','Achampet','Lingal','','',''],
 ...['Bollaram','Appapur'].map(b=>['Regular','FBO','Range office','Amrabad','Nagarkurnool','Achampet','Lingal','Lingal',b,'']),
 ['Outsourcing','Driver','Range office','Amrabad','Nagarkurnool','Achampet','Lingal','','','']];
const g=require('./gs.js')(emp,cat,[]),W='http://10.0.2.2:8000';
http.createServer((q,r)=>{let b='';q.on('data',x=>b+=x).on('end',()=>{let o;
 try{if(q.url.startsWith('/app-config'))o={loginApiUrl:W+'/login',employeeApiUrl:W+'/emp'};
 else if(q.url.startsWith('/emp'))o={ok:true,data:{employees:emp.slice(1).map(r=>({id:r[0],name:r[2],desig:r[3],place:r[8],division:r[9],range:r[10],section:r[11],beat:r[12],basecamp:r[13],additional:[]})),posts:cat.slice(1).map(r=>({desig:r[1],place:r[2],division:r[5],range:r[6],section:r[7],beat:r[8],basecamp:r[9]}))}};
 else if(q.url.startsWith('/state'))o={emp,log:g.log['Login log'].rows,cache:g.cache};
 else if(q.url.startsWith('/edit')){const r=g.log.Users.rows.find(r=>r[0]==='testa@example.com');r[1]='Other Person';r[2]='FRO';o=1;}
 else if(q.url.startsWith('/otp'))o=g.otp();
 else {for(const k in g.cache)if(k.startsWith('wait:'))delete g.cache[k];o=g.post(JSON.parse(b));}}catch(e){o={ok:false,error:String(e.stack)};}
 console.log(q.url,b.slice(0,400),'=>',JSON.stringify(o).slice(0,300));r.end(JSON.stringify(o));});}).listen(8000);
