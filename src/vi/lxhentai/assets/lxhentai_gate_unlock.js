(function() {
  try {
    var csrf = (typeof csrf_token !== 'undefined' && csrf_token) ? csrf_token : '';
    fetch('/get_token', {
      method: 'POST',
      credentials: 'same-origin',
      headers: {
        'Accept': 'application/json',
        'Content-Type': 'application/json',
        'X-CSRF-TOKEN': csrf
      },
      body: JSON.stringify({ 'cf-turnstile-response': __LX_GATE_TOKEN__ })
    }).then(function() {
      setTimeout(function() { location.reload(); }, 200);
    }).catch(function() {
      setTimeout(function() { location.reload(); }, 200);
    });
    return 'posted';
  } catch (e) {
    return 'ERR ' + e;
  }
})()
