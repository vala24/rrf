const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const source = fs.readFileSync(require('node:path').join(__dirname, '../assets/fill.js'), 'utf8');
class Input {
  constructor(type, props = {}) { Object.assign(this,{type, disabled:false, readOnly:false, autocomplete:'', isConnected:true, events:[]},props); }
  set value(v){this._value=v;} get value(){return this._value||'';}
  getClientRects(){return this.hidden?[]:[{}];}
  dispatchEvent(e){this.events.push(e.type);}
}
function scenario({origin='https://example.com',protocol='https:',action='https://example.com/login',method='post',multiple=false,hidden=false,frame=false,readOnly=false,userRequired=true}={}){
  const u=new Input('text',{autocomplete:'username'}),p=new Input('password',{hidden,readOnly});
  const form={action,method,elements:userRequired?[u,p]:[p]};p.form=form;
  const window={};window.top=frame?{}:window;
  const ctx=vm.createContext({location:{origin,protocol,href:origin+'/login'},window,URL,HTMLInputElement:Input,Event:class{constructor(type){this.type=type;}},getComputedStyle:()=>({display:'block',visibility:'visible'}),document:{querySelectorAll:()=>multiple?[p,new Input('password')]:[p]}});
  const f=vm.runInContext(source,ctx);
  return {result:f('https://example.com','demo','fake-password'),u,p};
}
const good=scenario();assert.equal(good.result,true);assert.equal(good.p.value,'fake-password');assert.equal(good.u.value,'demo');
for(const config of [{origin:'https://evil.com'},{origin:'https://example.com:8443'},{protocol:'http:'},{action:'https://evil.com/login'},{method:'get'},{multiple:true},{hidden:true},{frame:true},{readOnly:true},{userRequired:false}]){
 const r=scenario(config);assert.equal(r.result,false,JSON.stringify(config));assert.equal(r.p.value,'');
}
console.log('PASS: explicit fill allows matching HTTPS form; rejects wrong origin, port, HTTP, GET, cross-origin action, ambiguous / hidden / readonly forms, iframe and missing username');
