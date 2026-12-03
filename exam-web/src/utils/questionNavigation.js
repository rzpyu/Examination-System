/** Question IDs are identities, never indexes. Completion is explicit for multi/text answers. */
export function createQuestionNavigation({questions,current,select,locked,onEmpty=()=>{},onLast=()=>{},schedule=setTimeout,cancel=clearTimeout,delay=350}) {
  let pending=null
  function stop(){if(pending!==null)cancel(pending);pending=null}
  function index(){return questions().findIndex(q=>q.questionId===current()?.questionId)}
  function go(questionId){
    stop()
    if(locked())return false
    const target=questions().find(q=>q.questionId===questionId)
    if(!target||target.questionId===current()?.questionId)return false
    select(target);return true
  }
  function move(step){const i=index();if(i<0)return false;return go(questions()[i+step]?.questionId)}
  function complete(){
    stop();if(locked()||!current())return false
    if(!String(current().studentAnswer||'').trim()){onEmpty();return false}
    if(index()===questions().length-1){onLast();return false}
    return move(1)
  }
  return {
    go,move,complete,cancel:stop,
    answered(){
      stop();const source=current()
      if(locked()||!source||!['SINGLE','JUDGE'].includes(source.questionType)||!String(source.studentAnswer||'').trim())return
      const id=source.questionId
      pending=schedule(()=>{pending=null;if(current()?.questionId===id&&!locked())complete()},delay)
    }
  }
}
