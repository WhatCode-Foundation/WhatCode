// The Agent, Plugins, API tester and SQL screens in the app's default dark blue theme. The words are the app's own;
// the request, the plugin and the tables are made-up samples.

function Bar({ title, beta, pill }) {
  return (
    <div className="ex-bar">
      <span className="ed-burger">{'\u2630'}</span>
      <span className="tl-title">{title}</span>
      {beta && <span className="tl-pill">Beta</span>}
      {pill && <span className="tl-pill">{pill}</span>}
      <span className="tl-end">{'\u22EE'}</span>
    </div>
  )
}

function Card({ head, children }) {
  return (
    <div className="tl-card">
      <b>{head}</b>
      {children && <span>{children}</span>}
    </div>
  )
}

export function AgentMock() {
  return (
    <>
      <Bar title="Agent" beta pill="Ready" />
      <div className="tl-body">
        <p className="tl-head">What should we build?</p>
        <Card head="Explain the structure of this project" />
        <Card head="Find bugs or issues in the main code" />
        <Card head="Run the tests and fix any failures" />
        <div className="tl-compose">
          <span>Ask the agent to do something{'\u2026'}</span>
          <div><span>+</span><span>Plan</span><span>Voice</span><span className="tl-button">Send</span></div>
        </div>
      </div>
    </>
  )
}

export function PluginsMock() {
  return (
    <>
      <Bar title="Plugins" />
      <div className="tl-body">
        <Card head="Todo Lens">Lists the TODO notes of your project</Card>
        <p>Plugins add commands, panels, themes and more. Each one lists what it may do before it is installed.</p>
      </div>
    </>
  )
}

export function ApiMock() {
  return (
    <>
      <Bar title="API tester" />
      <div className="tl-body">
        <div className="tl-url"><span className="tl-pill">GET</span><span>https://example.com/users</span></div>
        <span className="tl-button">Send</span>
        <Card head="HEADERS">Accept: application/json</Card>
        <Card head="RESPONSE">200 OK{'\n'}[{'{'} "id": 1, "name": "Sam" {'}'}]</Card>
      </div>
    </>
  )
}

export function SqlMock() {
  return (
    <>
      <Bar title="SQL schema editor" />
      <div className="tl-body">
        <Card head="users">id  INTEGER  PK{'\n'}name  TEXT{'\n'}email  TEXT</Card>
        <Card head="posts">id  INTEGER  PK{'\n'}user_id  INTEGER  {'\u2192'} users.id{'\n'}title  TEXT</Card>
      </div>
    </>
  )
}
