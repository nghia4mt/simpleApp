package app.morphe.extension.shared.spoof.js.nsigsolver.impl;

import java.util.Collections;
import java.util.List;

import app.morphe.extension.shared.spoof.js.nsigsolver.provider.JsChallengeProviderResponse;
import app.morphe.extension.shared.spoof.js.nsigsolver.provider.JsChallengeRequest;
import app.morphe.extension.shared.spoof.js.nsigsolver.runtime.JsRuntimeChalBaseJCP;
import app.morphe.extension.shared.spoof.js.nsigsolver.runtime.Script;
import app.morphe.extension.shared.spoof.js.nsigsolver.runtime.ScriptSource;

@SuppressWarnings("unused")
public class JsEngineChallengeProvider extends JsRuntimeChalBaseJCP {
    private static final JsEngineChallengeProvider INSTANCE = new JsEngineChallengeProvider();

    private JsEngineChallengeProvider() {}

    public static JsEngineChallengeProvider getInstance() {
        return INSTANCE;
    }

    @Override
    protected String runJsRuntime(String script) {
        return "";
    }

    public void setPlayerJS(String playerJS, String playerJSHash) {}

    public void warmup() {}

    @Override
    public List<JsChallengeProviderResponse> bulkSolve(List<JsChallengeRequest> requests) {
        return Collections.emptyList();
    }
}
