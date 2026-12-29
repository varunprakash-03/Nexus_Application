(() => {
  const panel = document.querySelector('#leave')
  const form = panel.querySelector('form')
  const feedback = panel.querySelector('#feedback')
  const receipts = panel.querySelector('#receipts')
  const refresh = panel.querySelector('#reload')
  const endpoint = '/api/backup/leave'
  let token, key
  const labels = {QUEUED:'Queued', RETRY:'Waiting to retry', SUBMITTED:'Submitted to Nexus', REVIEW:'Check with HR'}
  const details = {SAVED:'Saved in backup', RECEIVED:'Nexus confirmed receipt', INVALID_OR_PAST:'Invalid or past dates',
    ACCESS_DENIED:'Permission or configuration issue', CONFLICT:'Overlapping leave or request conflict',
    UNCONFIRMED:'Receipt unconfirmed'}

  function receipt(item) {
    const row = document.createElement('details')
    const summary = document.createElement('summary')
    summary.textContent = item.starts+' – '+item.ends+' · '+labels[item.status]
    row.append(summary)
    const note = text => {
      const line = document.createElement('small')
      line.textContent = text
      row.append(line)
    }
    note('Request '+item.id)
    if(item.leaveId) note('Nexus leave '+item.leaveId)
    for(const event of item.history) {
      note(new Date(event.recordedAt).toLocaleString()+' · '+details[event.detail])
    }
    if(item.status==='REVIEW') note('Check Nexus or contact HR before submitting again.')
    return row
  }

  async function load() {
    refresh.disabled = true
    try {
      const response = await fetch(endpoint,{headers:{Accept:'application/json'}})
      if(response.status===403){panel.hidden=true;return}
      if(response.status===401||response.redirected){location.assign('/login');return}
      if(!response.ok)throw Error()
      const inbox = await response.json()
      token = inbox.token
      panel.hidden = false
      form.hidden = !inbox.recoveryEnabled
      panel.querySelector('#availability').textContent = inbox.recoveryEnabled
        ? 'Save a request here only if Nexus is unavailable. Delivery is automatic when Nexus accepts requests.'
        : 'Submission is disabled on this backup server.'
      receipts.replaceChildren(...inbox.requests.map(receipt))
    } catch {
      panel.hidden = false
      feedback.textContent='Could not refresh leave status. Check again before resubmitting.'
    } finally { refresh.disabled=false }
  }
  form.oninput = () => { key=null; feedback.textContent='' }
  form.onsubmit = async event => {
    event.preventDefault()
    const data = Object.fromEntries(new FormData(form))
    if(data.ends<data.starts||!data.reason.trim()){feedback.textContent='Check the dates and reason.';return}
    key ??= crypto.randomUUID()
    for(const input of form.elements)input.disabled=true
    try {
      const response = await fetch(endpoint,{method:'POST',body:JSON.stringify(data),
        headers:{Accept:'application/json','Content-Type':'application/json','X-CSRF-TOKEN':token,'Idempotency-Key':key}})
      if(response.status===401||response.redirected){location.assign('/login');return}
      if(response.status===400){feedback.textContent='Check the dates and reason. Past dates are invalid.';return}
      if(response.status!==202)throw Error()
      feedback.textContent='Saved in backup. Refresh status to check delivery.'
      key=null
      form.reset()
      await load()
    } catch {
      feedback.textContent='Save unconfirmed. Refresh status or retry without changing the form.'
    } finally { for(const input of form.elements)input.disabled=false }
  }
  refresh.onclick=load
  load()
})()
