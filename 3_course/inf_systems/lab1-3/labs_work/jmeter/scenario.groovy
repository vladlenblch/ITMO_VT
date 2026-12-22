import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import groovy.util.XmlSlurper
import org.jsoup.Jsoup
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerProxy
import org.apache.jmeter.protocol.http.control.CookieManager
import org.apache.jmeter.protocol.http.control.HeaderManager
import org.apache.jmeter.protocol.http.control.Header
import org.apache.jmeter.protocol.http.util.HTTPFileArg

class JsfClient {
    def owner, props, doc, state, parent
    String error = ''
    long uploadMs
    CookieManager cookies = new CookieManager()

    JsfClient(props, owner) {
        this.props = props; this.owner = owner
        cookies.testStarted()
    }

    String getContext() { props.getProperty('context', '/labs-work-jmeter').replaceAll('/+$', '') }

    def send(String method, String page, Map fields, boolean ajax, File file, String failure = null) {
        def http = new HTTPSamplerProxy()
        http.setName(method + ' ' + page)
        http.setDomain(props.getProperty('host', '127.0.0.1'))
        http.setPort(Integer.parseInt(props.getProperty('port', '18082')))
        http.setProtocol(props.getProperty('protocol', 'http'))
        http.setPath(context + '/' + page)
        http.setMethod(method); http.setContentEncoding('UTF-8')
        http.setFollowRedirects(true); http.setUseKeepAlive(true)
        http.setConnectTimeout('15000'); http.setResponseTimeout(props.getProperty('responseTimeout', '60000'))
        http.setCookieManager(cookies)
        def headers = new HeaderManager()
        if (ajax) headers.add(new Header('Faces-Request', 'partial/ajax'))
        if (failure) headers.add(new Header('X-Lab-Import-Failure', failure))
        if (method == 'POST' && file == null) headers.add(new Header('Content-Type', 'application/x-www-form-urlencoded; charset=UTF-8'))
        http.setHeaderManager(headers)
        fields.each { key, value -> http.addArgument(key.toString(), value == null ? '' : value.toString()) }
        if (file != null) {
            http.setDoMultipartPost(true)
            http.setHTTPFiles([new HTTPFileArg(file.absolutePath, 'importForm:file', 'application/json')] as HTTPFileArg[])
        }
        http.sample()
    }

    void request(String method, String page, Map fields = [:], boolean ajax = false, File file = null, String failure = null) {
        def response = send(method, page, fields, ajax, file, failure)
        if (file != null) uploadMs = response.time
        parent.addSubResult(response)
        assert response.successful: "HTTP ${response.responseCode}: ${response.responseMessage}"
        consume(response.responseDataAsString)
    }

    void consume(String body) {
        error = ''
        if (body.contains('<partial-response>')) {
            def xml = new XmlSlurper(false, false).parseText(body)
            assert xml.error.size() == 0: xml.error.text()
            xml.changes.update.each { update ->
                String id = update.@id.text(), html = update.text()
                if (id.contains('jakarta.faces.ViewState')) state = html
                else {
                    def fragment = Jsoup.parseBodyFragment(html)
                    error += ' ' + fragment.select('.ui-messages-error-summary,.ui-messages-fatal-summary').text()
                    def old = doc.getElementById(id), updated = fragment.getElementById(id)
                    if (old != null && updated != null) old.replaceWith(updated)
                    else if (old != null) old.html(html)
                }
            }
            if (body.contains('"validationFailed":true') && !error.trim()) error = 'Ошибка проверки ввода'
        } else {
            doc = Jsoup.parse(body)
            state = doc.select('input[name=jakarta.faces.ViewState]').first()?.val()
            error = doc.select('.ui-messages-error-summary,.ui-messages-fatal-summary').text()
        }
        error = error.trim()
        assert doc != null && state: 'JSF page/ViewState missing'
    }

    def form(String id) { assert doc.getElementById(id) != null: "Form ${id} missing"; doc.getElementById(id) }
    Map fields(def form) {
        Map values = [:]
        form.select('input[name]').findAll { !(it.attr('type') in ['submit', 'file', 'button']) }.each { values[it.attr('name')] = it.val() }
        form.select('select[name]').each { select -> values[select.attr('name')] = (select.select('option[selected]').first() ?: select.select('option').first())?.val() ?: '' }
        values['jakarta.faces.ViewState'] = state
        values
    }
    def button(String label, def scope = doc) {
        def found = scope.select('button,input[type=submit]').find { (it.tagName() == 'input' ? it.val() : it.text()) == label }
        assert found != null: "Button ${label} missing"
        found
    }
    String name(def button) { button.attr('name') ?: button.id() }
    void click(String label, String page, Map values = [:]) {
        def b = button(label), f = b.closest('form')
        request('POST', page, fields(f) + [(name(b)): (b.tagName() == 'input' ? b.val() : name(b))] + values)
    }
    void ajax(def b, String execute, String render, Map values = [:]) {
        def f = b.closest('form'), source = name(b)
        Map data = execute == f.id() ? fields(f) : [:]
        data += [(f.id()): f.id(), (source): source, 'jakarta.faces.ViewState': state,
            'jakarta.faces.partial.ajax': 'true', 'jakarta.faces.source': source,
            'jakarta.faces.partial.execute': execute, 'jakarta.faces.partial.render': render]
        request('POST', 'index.xhtml', data + values, true)
    }
    void login() {
        request('GET', 'index.xhtml')
        click('Войти', 'index.xhtml', ['loginForm:login': owner])
        assert !error && doc.getElementById('loginForm:login') == null: "Login failed: ${error}"
    }
    void importsPage() { request('GET', 'imports.xhtml') }
    List upload(File file, String failure = null) {
        def f = form('importForm'), b = button('Импортировать', f)
        request('POST', 'imports.xhtml', fields(f) + [(name(b)): b.val()], false, file, failure)
        assert !error: error
        def accepted = form('importForm').text() =~ /Импорт принят, ID (\d+)/
        assert accepted.find(): 'Missing import ID in the upload response'
        String id = accepted.group(1)
        long deadline = System.currentTimeMillis() + 60_000
        while (true) {
            def row = history().find { it[0] == id }
            if (failure == 'pause') {
                assert row && row[1] == 'Выполняется': "Expected pending import ${id}: ${row}"
                return row
            }
            if (row && row[1] in ['Успешно', 'Ошибка']) {
                error = row[5]
                assert (row[1] == 'Успешно') == error.isEmpty(): "Unexpected import result: ${row}"
                return row
            }
            assert System.currentTimeMillis() < deadline: "Timeout waiting for import ${id}"
            Thread.sleep(500)
            importsPage()
        }
    }

    List history() {
        def rows = doc.getElementById('historyForm:table_data')?.select('tr') ?: []
        rows.collect { it.select('td') }.findAll { it.size() >= 6 }.collect { cells ->
            cells.take(4).collect { it.text() } + [cells[4].selectFirst('a[href]')?.attr('href'), cells[5].text()]
        }
    }

    void checkDownload(String href, File expected = null) {
        assert href?.startsWith(context + '/imports/download?id='): "Unexpected download URL: ${href}"
        def response = send('GET', href.substring(context.length() + 1), [:], false, null)
        boolean passed = expected == null ? response.responseCode == '404' :
                response.responseCode == '200' && Arrays.equals(response.responseData, expected.bytes)
        response.setSuccessful(passed)
        parent.addSubResult(response)
        assert passed: "Download ${href}: HTTP ${response.responseCode}, unexpected result"
    }
    Map lookup(def id) {
        request('GET', 'index.xhtml')
        def input = doc.select('input[id$=":lookup"]').first()
        assert input != null
        def f = input.closest('form'), b = button('Открыть', f)
        ajax(b, f.id(), 'detailForm:content pageMessages', [(input.attr('name')): id])
        if (error) return null
        def content = doc.getElementById('detailForm:content')
        if (content.select('table.detail').isEmpty()) return null
        Map detail = [:]
        content.select('table.detail tr').each { tr -> detail[tr.select('th').text()] = tr.select('td').text() }
        detail
    }
    void prepare(String kind) {
        def b = button(kind == 'edit' ? 'Изменить' : 'Удалить', form('detailForm'))
        ajax(b, name(b), kind == 'edit' ? 'editorForm pageMessages' : 'deleteForm pageMessages')
        assert !error: error
    }
    void newGroup() {
        request('GET', 'index.xhtml')
        def b = button('+ Новая группа')
        ajax(b, name(b), 'editorForm')
    }
    void save(Map overrides = [:]) {
        def f = form('editorForm'), values = fields(f)
        overrides.each { k, v -> values['editorForm:' + k] = v }
        ajax(button('Сохранить', f), 'editorForm', 'editorForm:formMessages pageMessages listForm:table groupTotal specialForm:group specialResults detailForm:content', values)
    }
    void delete() {
        ajax(button('Удалить', form('deleteForm')), 'deleteForm', 'deleteForm:messages pageMessages listForm:table groupTotal specialForm:group specialResults detailForm:content')
    }
}


String stage = args[0], test = args.size() > 1 ? args[1] : ''
int user = ctx.threadNum
boolean storage = vars.get('verifyFiles') == 'true'
boolean demoFailure = props.getProperty('demoFailure', 'false') == 'true'
def importTests = ['files', 'passport', 'location', 'business']
def folder = new File(props.getProperty('out', props.getProperty('planDir', '.') + '/run'))
def makeFile = { String name, rows ->
    def file = new File(folder, 'inputs/' + props.getProperty('activeRunId') + '-' + name + '.json'); file.parentFile.mkdirs()
    file.setText(JsonOutput.prettyPrint(JsonOutput.toJson(rows)), 'UTF-8'); file
}
def b = vars.getObject('browser')
if (b != null) b.parent = SampleResult
String run = props.getProperty('activeRunId', '')
try {
    if (stage == 'fault') {
        String login = props.getProperty('uploadUser')
        b = new JsfClient(props, login); b.parent = SampleResult; b.login(); b.importsPage()
        String failure = props.getProperty('uploadFailure', '')
        def row = b.upload(new File(props.getProperty('uploadFile')), failure)
        assert row[2] == login && !row[4]: "Unexpected import: ${row}"
        long uploadMs = b.uploadMs
        if (failure == 'pause') {
            assert uploadMs < 15_000: "Upload took ${uploadMs} ms during a 15-second pause"
        } else assert row[1] == 'Ошибка' && b.error.contains('S3'): row
        folder.mkdirs()
        new File(folder, 'fault-summary.json').setText(
                JsonOutput.prettyPrint(JsonOutput.toJson([uploadMs: uploadMs, error: b.error, row: row])), 'UTF-8')
        new File(folder, 'report.txt').setText("Импорт ${row[0]}, ответ за ${uploadMs} мс. ${row[1]} ${b.error}\n", 'UTF-8')
    } else if (stage == 'setup') {
        run = props.getProperty('runId', 'jm_' + System.currentTimeMillis())
        props.setProperty('activeRunId', run)
        props.put('outcomes', Collections.synchronizedList([])); props.put('checks', Collections.synchronizedList([]))
        props.put('locationBase', System.currentTimeMillis() * 100)
        if (!storage) {
            b = new JsfClient(props, 'admin'); b.parent = SampleResult; b.login(); b.importsPage()
            def rows = ['edit', 'delete', 'mixed'].collect { key ->
                [name: run + '-' + key, coordinates: [x: 10.5, y: 20], studentsCount: 25, expelledStudents: 1,
                 transferredStudents: 2, formOfEducation: 'FULL_TIME_EDUCATION', shouldBeExpelled: 1, averageMark: 4.5]
            }
            b.upload(makeFile('setup', rows)); assert !b.error: b.error
            b.request('GET', 'index.xhtml')
            def options = b.doc.getElementById('specialForm:group').select('option')
            def ids = ['edit', 'delete', 'mixed'].collectEntries { key ->
                def option = options.find { it.text().contains(run + '-' + key + ' (ID ') }
                assert option != null: 'Setup group missing: ' + key
                [(key): option.val()]
            }
            props.put('ids', ids)
            def fixtures = ids.collectEntries { kind, id ->
                def detail = b.lookup(id)
                def number = detail['Координаты'] =~ /#(\d+)/
                assert number.find()
                [(kind): [groupId: id, coordinatesId: number.group(1)]]
            }
            props.put('setupFixtures', fixtures)
            props.put('coordinates', fixtures.edit.coordinatesId)
        }
    } else if (stage == 'login') {
        String login = test in ['edit', 'delete'] ? 'admin' : run + '-user-' + user
        b = new JsfClient(props, login); b.parent = SampleResult; b.login(); vars.putObject('browser', b)
    } else if (stage == 'prepare') {
        if (test == 'create') b.newGroup()
        else if (test in ['edit', 'delete', 'mixed']) {
            assert b.lookup(props.get('ids')[test]) != null
            b.prepare(test == 'edit' || test == 'mixed' && user == 0 ? 'edit' : 'delete')
        } else {
            b.importsPage()
            def template = new File(props.getProperty('planDir', '.'), 'data/import.json')
            def rows = new JsonSlurper().parseText(template.getText('UTF-8').replace('__RUN__', run).replace('__CASE__', test).replace('__USER__', user.toString()))
            rows.eachWithIndex { row, i ->
                row.groupAdmin.location.x = props.get('locationBase') + importTests.indexOf(test) * 10 + user * 2 + i
                row.groupAdmin.location.name = run + '-' + test + '-user-' + user + '-location-' + i
            }
            if (test == 'passport') rows[1].groupAdmin.passportID = run + '-shared-passport'
            if (test == 'location') rows[1].groupAdmin.location.x = props.get('locationBase') + 29
            vars.putObject('file', makeFile(test + '-' + user, rows))
        }
    } else if (stage == 'mutate') {
        def row
        if (test == 'create') {
            b.save([name: run + '-same-name', coordinates: props.get('coordinates'), students: 25, expelled: 1,
                    transferred: 2, education: 'FULL_TIME_EDUCATION', should: 1, mark: '4.5', semester: '', admin: ''])
        } else if (test == 'edit' || test == 'mixed' && user == 0) b.save([name: run + '-edited-' + test + '-' + user])
        else if (test in ['delete', 'mixed']) b.delete()
        else row = b.upload(vars.getObject('file'), test == 'business' && user == 1 ? 'business' : null)
        def result = [test: test, user: user, success: !b.error, error: b.error]
        if (test in importTests) {
            result += [status: row[1], owner: row[2], count: row[3]]
            if (storage) {
                result += [id: row[0], download: row[4]]
                if (result.success) b.checkDownload(row[4], vars.getObject('file'))
                else assert !row[4]: 'A failed import has a download link'
            }
        }
        props.get('outcomes').add(result)
    } else if (stage == 'verify' && user == 0) {
        def rows = props.get('outcomes').findAll { it.test == test }
        int expected = test == 'files' ? 2 : 1, actual = rows.count { it.success }
        boolean passed = rows.size() == 2 && actual == expected
        if (test == 'create') passed &= rows.findAll { !it.success }.every { it.error.contains('названием') }
        if (test in ['edit', 'delete', 'mixed']) {
            passed &= rows.findAll { !it.success }.every { it.error.contains('другим пользователем') || it.error.contains('не найдена') }
        }
        if (test == 'delete') passed &= b.lookup(props.get('ids').delete) == null
        if (test in importTests) {
            passed &= rows.every { it.owner == run + '-user-' + it.user &&
                    (it.success ? it.status == 'Успешно' && it.count == '2' : it.status == 'Ошибка' && !it.count) }
            if (test == 'passport') passed &= rows.findAll { !it.success }.every { it.error.contains('паспорт') }
            if (test == 'location') passed &= rows.findAll { !it.success }.every { it.error.contains('координатами') }
            if (test == 'business') passed &= rows.findAll { !it.success }.every {
                it.user == 1 && it.error.contains('Демонстрационная ошибка импорта')
            }
            if (storage || test != 'files') {
                b.request('GET', 'index.xhtml')
                def names = b.doc.getElementById('specialForm:group').text()
                passed &= rows.every { row ->
                    ['first', 'second'].every { names.contains(run + '-' + test + '-user-' + row.user + '-' + it + ' (ID ') == row.success }
                }
            }
            if (storage) {
                def other = rows.find { it.user != user }
                if (other?.success) b.checkDownload(other.download)
                rows.findAll { !it.success }.each { b.checkDownload(b.context + '/imports/download?id=' + it.id) }
            }
        }
        props.get('checks').add([test: test, passed: passed, expectedSuccesses: expected, actualSuccesses: actual, responses: rows])
        assert passed: 'Unexpected outcome: ' + rows
    } else if (stage == 'summary') {
        def groups = storage ? ['Импорт и хранилище': demoFailure ? importTests : importTests.take(3)] :
                ['Создание': ['create'], 'Редактирование': ['edit'], 'Удаление': ['delete', 'mixed'], 'Импорт': importTests.take(3)]
        def results = groups.collect { title, tests ->
            def checks = props.get('checks').findAll { it.test in tests }
            [scenario: title, passed: checks.size() == tests.size() && checks.every { it.passed }, checks: checks]
        }
        folder.mkdirs()
        def summary = [runId: run, results: results]
        if (!storage) summary.setupFixtures = props.get('setupFixtures')
        new File(folder, 'summary.json').setText(JsonOutput.prettyPrint(JsonOutput.toJson(summary)), 'UTF-8')
        def labels = [create: 'Одинаковое название', edit: 'Два изменения', delete: 'Два удаления',
                      mixed: 'Изменение и удаление', files: 'Два разных файла', passport: 'Одинаковый паспорт',
                      location: 'Одинаковые X, Y, Z', business: 'Ошибка бизнес-логики']
        new File(folder, 'report.txt').withWriter('UTF-8') { out ->
            results*.checks.flatten().each { check ->
                out.println("${check.passed ? 'OK' : 'FAIL'}  ${labels[check.test]} | успешно ${check.actualSuccesses} из 2, ожидалось ${check.expectedSuccesses}")
                if (check.test == 'business') check.responses.findAll { it.error }.each { out.println("    Импорт ${it.id} | ${it.error}") }
            }
        }
        assert results.every { it.passed }: 'See summary.json'
    }
    SampleResult.setSuccessful(true); SampleResult.setResponseCode('200'); SampleResult.setResponseMessage('OK')
    SampleResult.setResponseData(stage + ' ' + test, 'UTF-8')
} catch (Throwable error) {
    SampleResult.setSuccessful(false); SampleResult.setResponseCode('500'); SampleResult.setResponseMessage(error.message ?: error.class.simpleName)
    SampleResult.setResponseData(error.toString(), 'UTF-8'); log.warn(stage + ' ' + test, error)
}
