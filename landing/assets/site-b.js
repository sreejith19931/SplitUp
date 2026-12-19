(function(){
'use strict';
var root=document.documentElement;
var reduce=window.matchMedia&&window.matchMedia('(prefers-reduced-motion: reduce)').matches;
var $=function(s,c){return (c||document).querySelector(s)};
var $$=function(s,c){return Array.prototype.slice.call((c||document).querySelectorAll(s))};

/* Theme */
function applyTheme(t){root.setAttribute('data-theme',t);var btn=$('#themeToggle');if(btn)btn.setAttribute('aria-label','Switch to '+(t==='dark'?'light':'dark')+' theme');var m=$('meta[name=theme-color]');if(m)m.setAttribute('content',t==='dark'?'#080f24':'#f2f5ff');}
var saved=null;try{saved=localStorage.getItem('splitup-theme')}catch(e){}
if(!saved&&window.matchMedia&&window.matchMedia('(prefers-color-scheme: dark)').matches)saved='dark';
applyTheme(saved==='dark'?'dark':'light');
var themeBtn=$('#themeToggle');if(themeBtn)themeBtn.addEventListener('click',function(){var next=root.getAttribute('data-theme')==='dark'?'light':'dark';applyTheme(next);try{localStorage.setItem('splitup-theme',next)}catch(e){}});

/* Header and mobile menu */
var header=$('#siteHeader'),progress=$('#scrollProgress');
function onScroll(){var y=window.scrollY||0;if(header)header.classList.toggle('scrolled',y>12);if(progress){var h=document.documentElement.scrollHeight-window.innerHeight;progress.style.width=(h>0?Math.min(100,y/h*100):0)+'%';}}
window.addEventListener('scroll',onScroll,{passive:true});onScroll();
var menuBtn=$('#menuBtn'),nav=$('#navLinks');
if(menuBtn&&nav){menuBtn.addEventListener('click',function(){var open=nav.classList.toggle('open');menuBtn.setAttribute('aria-expanded',open?'true':'false');menuBtn.setAttribute('aria-label',open?'Close menu':'Open menu');});$$('a',nav).forEach(function(a){a.addEventListener('click',function(){nav.classList.remove('open');menuBtn.setAttribute('aria-expanded','false')})});document.addEventListener('click',function(e){if(nav.classList.contains('open')&&!nav.contains(e.target)&&!menuBtn.contains(e.target)){nav.classList.remove('open');menuBtn.setAttribute('aria-expanded','false')}});}

/* Reveal on scroll */
var reveals=$$('.reveal');
if(reduce||!('IntersectionObserver' in window)){reveals.forEach(function(el){el.classList.add('is-in')})}
else{var io=new IntersectionObserver(function(entries){entries.forEach(function(en){if(en.isIntersecting){en.target.classList.add('is-in');io.unobserve(en.target)}})},{threshold:.12,rootMargin:'0px 0px -40px 0px'});reveals.forEach(function(el){io.observe(el)})}

/* Hero: count up and interactive settlement */
var totalEl=$('#billTotal');
if(totalEl){var target=Number(totalEl.getAttribute('data-total'))||90;if(reduce){totalEl.textContent=String(target)}else{var start=null;var tick=function(ts){if(!start)start=ts;var p=Math.min(1,(ts-start)/900);var eased=1-Math.pow(1-p,3);totalEl.textContent=String(Math.round(target*eased));if(p<1)requestAnimationFrame(tick)};requestAnimationFrame(tick)}}
var demo=$('#splitDemo'),people=$$('.person',demo||document),toast=$('#demoToast'),paidCount=$('#paidCount'),leftText=$('#leftText'),paidMeter=$('#paidMeter');
function updateDemo(changed){
 if(!people.length)return;
 var paid=0,due=0;
 people.forEach(function(card){var isPaid=card.getAttribute('data-state')==='paid';var share=Number(card.getAttribute('data-share'))||0;if(isPaid){paid++;card.querySelector('.status').textContent='Paid'}else{due+=share;card.querySelector('.status').textContent='Owes you'}var small=card.querySelector('.who small');if(small)small.textContent=isPaid?'Tap to change':'Tap to settle';});
 var n=people.length;
 if(paidCount)paidCount.textContent=paid+' of '+n+' settled';
 if(leftText)leftText.textContent=due>0?'€'+due+' left':'All settled';
 if(paidMeter)paidMeter.style.width=(paid/n*100)+'%';
 if(toast){var msg=due===0?'All settled. Nobody needs a reminder.':(paid===0?'Nobody has paid yet. Tap a name to settle it.':(due===30?'One payment left. Rahul owes you €30.':('€'+due+' is still open across '+(n-paid)+' people.')));toast.textContent=msg;toast.classList.remove('bump');void toast.offsetWidth;toast.classList.add('bump');}
 if(changed){changed.classList.remove('just-changed');void changed.offsetWidth;changed.classList.add('just-changed');}
}
people.forEach(function(card){card.addEventListener('click',function(){var paid=card.getAttribute('data-state')==='paid';card.setAttribute('data-state',paid?'due':'paid');updateDemo(card);})});
updateDemo(null);
var chip=$('#currencyChip');if(chip){var rates=[['EUR → CNY','7.84'],['EUR → USD','1.08'],['EUR → INR','93.20']],ri=0;chip.addEventListener('click',function(){ri=(ri+1)%rates.length;var s=chip.querySelector('span'),b=chip.querySelector('b');if(s)s.textContent=rates[ri][0];if(b)b.textContent=rates[ri][1];chip.animate?chip.animate([{transform:'rotate(3deg) scale(1)'},{transform:'rotate(-2deg) scale(1.06)'},{transform:'rotate(3deg) scale(1)'}],{duration:350,easing:'ease-out'}):null;});}

/* Split mode demo */
var modes={equal:{rows:[['A','Anita','€30.00'],['R','Rahul','€30.00'],['M','Meera','€30.00']],note:'Split equally: each person pays €30.00.',total:'€90.00'},custom:{rows:[['A','Anita','€25.00'],['R','Rahul','€20.00'],['M','Meera','€45.00']],note:'Custom shares: you entered exact amounts. The three shares add up to €90.00.',total:'€90.00'},items:{rows:[['A','Anita','€34.00'],['R','Rahul','€38.00'],['M','Meera','€18.00']],note:'By items: grilled fish went to Anita, pasta and drinks to Rahul, desserts to Meera. Total €90.00.',total:'€90.00'}};
var modeRows=$('#modeRows'),modeNote=$('#modeNote'),modeBody=$('#modeBody');
function setMode(name){var data=modes[name];if(!data||!modeRows)return;var av=['av-a','av-b','av-c'];modeRows.innerHTML=data.rows.map(function(r,i){return '<div class="mode-row"><span class="avatar '+av[i]+'">'+r[0]+'</span><b>'+r[1]+'</b><em>'+r[2]+'</em></div>'}).join('');if(modeNote)modeNote.textContent=data.note;$$('.mode-tabs button').forEach(function(b){b.setAttribute('aria-selected',b.getAttribute('data-mode')===name?'true':'false')});$$('.step').forEach(function(s){s.classList.toggle('is-active',s.getAttribute('data-mode')===name)});if(modeBody&&!reduce){modeBody.classList.remove('swap');void modeBody.offsetWidth;modeBody.classList.add('swap')}}
$$('.mode-tabs button').forEach(function(b){b.addEventListener('click',function(){setMode(b.getAttribute('data-mode'))})});
$$('.step').forEach(function(s){s.addEventListener('click',function(){setMode(s.getAttribute('data-mode'))})});

/* Lightbox */
var lb=$('#lightbox'),lbImg=$('#lightboxImg'),lbCap=$('#lightboxCaption'),lbClose=$('#lightboxClose');
if(lb&&lb.showModal){$$('.shot').forEach(function(btn){btn.addEventListener('click',function(){lbImg.src=btn.getAttribute('data-full');lbImg.alt=btn.querySelector('img')?btn.querySelector('img').alt:'';lbCap.textContent=btn.getAttribute('data-caption')||'';lb.showModal()})});if(lbClose)lbClose.addEventListener('click',function(){lb.close()});lb.addEventListener('click',function(e){if(e.target===lb)lb.close()});}

/* Copy hash */
$$('.copy-btn').forEach(function(btn){btn.addEventListener('click',function(){var txt=btn.getAttribute('data-copy')||'';var done=function(){btn.textContent='Copied';btn.classList.add('done');setTimeout(function(){btn.textContent='Copy';btn.classList.remove('done')},1800)};if(navigator.clipboard&&navigator.clipboard.writeText){navigator.clipboard.writeText(txt).then(done).catch(function(){fallbackCopy(txt);done()})}else{fallbackCopy(txt);done()}})});
function fallbackCopy(t){var ta=document.createElement('textarea');ta.value=t;ta.style.position='fixed';ta.style.opacity='0';document.body.appendChild(ta);ta.select();try{document.execCommand('copy')}catch(e){}document.body.removeChild(ta)}
})();
