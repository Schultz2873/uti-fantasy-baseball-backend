const assert = require('node:assert/strict');
const fs = require('node:fs');
const season = 2026;
const clubs = Array.from({length: 30}, (_, n) => ({id: 101+n, name: 'Synthetic Club '+n, abbreviation: 'C'+String(n).padStart(2,'0')}));
const person = id => ({id, fullName: 'Synthetic Player '+id});
const hitters = [{gamesPlayed: 20, plateAppearances: 80, atBats: 70, hits: 20, runs: 10, homeRuns: 2, rbi: 9, stolenBases: 1, caughtStealing: 0, totalBases: 31, strikeOuts: 12, baseOnBalls: 10, avg: '.286'}][0];
const pitchers = {gamesPitched: 5, gamesStarted: 5, atBats: 100, hits: 20, earnedRuns: 9, wins: 2, losses: 0, qualityStarts: 4, saves: 0, blownSaves: 0, strikeOuts: 32, baseOnBalls: 8, outs: 90, inningsPitched: '30.0', holds: 0, avg: '.200', whip: '0.933', era: '2.70'};
const rosterLeague = 'oiz2eqh6mvnrbhzy'; // Required by the checked-in, pinned exporter contract. No provider calls.
const names = ['Synthetic North','Synthetic South'];
const teams = Object.fromEntries(names.map((name,n) => [name, {franchise:'synthetic'+n, legacySlug:'synthetic'+n, fantraxTeamId:'syntheticTeam'+n, expectedEntries:30}]));
const rosters = {}, teamInfo = {}, catalog = {};
for (const [n,name] of names.entries()) {
  const id = teams[name].fantraxTeamId;
  teamInfo[id] = {id, name};
  rosters[id] = {teamName:name, rosterItems:[]};
  for (let i=0;i<30;i++) {
    const mlbId=900000+n*30+i, key='Synthetic'+mlbId;
    rosters[id].rosterItems.push({id:key,position:'UT',status:'ACTIVE'});
    catalog[key]={fantraxId:key,name:person(mlbId).fullName,team:clubs[n].abbreviation,position:'DH'};
  }
}
const leagueId = '6cjtuqcvmicf87yd';
const windows = Array.from({length:24},(_,n) => ({
  number:n+1, startDate:new Date(Date.UTC(2026,3,1+n*7)).toISOString(),
  endDate:new Date(Date.UTC(2026,3,1+(n+1)*7)-1000).toISOString(),
}));
const stage = process.env.REHEARSAL_STAGE ?? 'seed';
const dates = new Map();
const realGames = new Map();
for(let n=0;n<2430;n++) {
  const isSimulatedFinal = n < (stage==='seed'?585:586);
  const start = new Date(Date.UTC(2026,3,1+Math.floor(n/15),16,n%15));
  const date = start.toISOString().slice(0,10);
  const home=clubs[(n%15)*2], away=clubs[(n%15)*2+1];
  const game={gamePk:700001+n,gameType:'R',gameDate:start.toISOString(),officialDate:date,status:{detailedState:isSimulatedFinal?'Final':'Scheduled'},teams:{home:{team:home},away:{team:away}}};
  if(!dates.has(date))dates.set(date,[]);
  dates.get(date).push(game);
  if(isSimulatedFinal)realGames.set(game.gamePk,{home,away});
}
const split = (team,group) => ({team,player:person(900000+(team.id-101)+(group==='pitching'?30:0)), numTeams:1,
  stat:group==='pitching'?pitchers:hitters});
const groupRows = (group, rows, type='season') => ({group:{displayName:group},type:{displayName:type},totalSplits:rows.length,splits:rows});
const answer = value => Response.json(value);
global.fetch = async (input, options) => {
  const url = new URL(input);
  const name=url.pathname.split('/').at(-1);
  if(url.hostname==='www.fantrax.com') {
    assert.equal(options.method, 'POST');
    assert.equal(options.redirect, 'error');
    assert.ok(!url.searchParams.has('apiKey'));
    assert.ok(JSON.parse(options.body).apiKey === 'synthetic-only');
    const sources={getTeamRosters:{rosters},getLeagueInfo:{teamInfo,seasonYear:season,scoringPeriods:windows,playoffs:{used:true,firstPlayoffPeriod:22}},getPlayerIds:catalog};
    assert.ok(Object.hasOwn(sources,name),'Unexpected Fantrax fixture request');
    return answer(sources[name]);
  }
  assert.equal(url.hostname,'statsapi.mlb.com','External network use denied in fixture');
  if(name==='players')return answer({people:Array.from({length:60},(_,i)=>person(900000+i))});
  if(name==='teams')return answer({teams:clubs});
  if(name==='schedule')return answer({totalGames:2430,dates:[...dates].map(([date,games])=>({date,games}))});
  if(name==='stats'){
    if(url.searchParams.has('teamId')){
      const team=clubs.find(c=>c.id===Number(url.searchParams.get('teamId')));
      return answer({stats:['hitting','pitching'].map(g=>groupRows(g,[split(team,g)]))});
    }
    const group=url.searchParams.get('group');
    const rows=clubs.map(team=>split(team,group));
    return answer({stats:[groupRows(group,stage==='partial'&&group==='hitting'?rows.slice(1):rows),groupRows(group,rows,'seasonAdvanced')]});
  }
  if(name==='boxscore'){
    const game=Number(url.pathname.split('/').at(-2));
    const pair=realGames.get(game);
    assert.ok(pair,'No synthetic game available');
    const box={};
    for(const side of ['home','away']){
      const team=pair[side], n=team.id-101;
      const players={};
      for(let i=0;i<15;i++){
        const batter=900000+(n+i)%30, pitcher=900030+(n+i)%30;
        players['ID'+batter]={person:person(batter),stats:{batting:{runs:1,homeRuns:game===700001&&i===0&&['correct','partial','recover'].includes(stage)?2:1,rbi:1,totalBases:4,baseOnBalls:0,stolenBases:0,caughtStealing:0,hits:1,atBats:4}}};
        if(i<3)players['ID'+pitcher]={person:person(pitcher),stats:{pitching:{strikeOuts:3,earnedRuns:1,outs:9,baseOnBalls:1,hits:3,atBats:12,saves:0,holds:0,blownSaves:0}}};
      }
      box[side]={team,players};
    }
    return answer({teams:box});
  }
  throw Error('Unexpected MLB fixture request: '+url.pathname);
};
if(require.main===module)fs.writeFileSync(process.argv[2], JSON.stringify({league:'uti',leagueName:'Synthetic Rehearsal League',season:2027,seasonStatus:'PLANNED',fantraxLeagueId:rosterLeague,teams}));
