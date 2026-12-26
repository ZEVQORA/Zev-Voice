package com.zevqora.zevvoice;
import java.util.ArrayList;
public class DraftFlowTest {
    static final Object A = new Object(), B = new Object();
    static void check(boolean ok, String name) { if (!ok) throw new AssertionError(name); System.out.println("PASS " + name); }
    static long working(DraftFlow f) { if (!f.start(A)) throw new AssertionError("start"); return f.process(); }
    static boolean ready(DraftFlow f, long id, String raw, String clean) {
        return f.receive(id,A,raw,clean,"mock_output");
    }
    static class FakeClock implements MockProvider.Scheduler {
        Runnable job;
        public void after(long ms, Runnable task) { job = task; }
        public void clear() { job = null; }
    }
    public static void main(String[] args) {
        var f = new DraftFlow();
        var commits = new ArrayList<String>();
        f.bind(A);
        long first = working(f);
        check(!f.insert(A,commits::add) && commits.isEmpty(),"no insertion while processing");
        check(ready(f,first,"эх","GitHub руу push") && commits.isEmpty(),"arrival does not insert");
        f.append(" хий"); f.erase();
        check(f.draft.equals("GitHub руу push хи"),"edit Cyrillic draft");
        f.restore();
        check(f.draft.equals("эх"),"restore original");
        f.append(" 👋"); f.erase();
        check(f.draft.equals("эх "),"whole code point deletion");
        check(!f.insert(A,t -> false) && f.state == DraftFlow.State.READY,"rejected insert keeps preview");
        check(f.insert(A,commits::add) && commits.size()==1 && commits.get(0).equals("эх "),"explicit insert");
        check(!f.insert(A,commits::add),"no double insert");
        long stale = working(f);
        f.bind(A);
        long current = working(f);
        check(!ready(f,stale,"old","old") && ready(f,current,"new","new"),"drop result after field change");
        f.cancel();
        check(!f.insert(A,commits::add) && f.draft.isEmpty(),"cancel clears preview");
        long pending = working(f);
        f.cancel();
        check(!ready(f,pending,"late","late"),"cancel invalidates pending response");
        f.bind(null);
        check(!f.start(A),"demo disabled in sensitive field");
        f.bind(A);
        check(f.fail(working(f),"timeout") && f.state==DraftFlow.State.ERROR && !f.insert(A,commits::add),"timeout does not insert");
        f.cancel();
        check(ready(f,working(f),"","   ") && f.state==DraftFlow.State.ERROR,"empty transcript does not insert");
        f.bind(A);
        var clock = new FakeClock();
        var provider = new MockProvider(clock);
        var fields = new ArrayList<String>();
        MockProvider.Callback result = (id,raw,cleaned,code) -> f.receive(id,A,raw,cleaned,code);
        provider.process(working(f),MockProvider.Case.OK,result);
        clock.job.run();
        f.erase(); f.append(".");
        String expected = "Сайн уу, 15:30-д уулзъя.";
        check(fields.isEmpty() && expected.equals(f.draft),"A stays empty through edit");
        check(f.insert(A,fields::add) && fields.size()==1 && expected.equals(fields.get(0)),"A exact punctuation");
        provider.process(working(f),MockProvider.Case.OK,result);
        f.bind(B); clock.job.run();
        check(!f.insert(B,fields::add) && fields.size()==1 && f.original.isEmpty(),"B rejects A callback");
        f.bind(A);
        check(!f.receive(working(f),B,"a","a","mock_output") && !f.matches(A),"connection mismatch before response");
        f.bind(A); ready(f,working(f),"a","a");
        check(!f.insert(B,fields::add) && fields.size()==1 && f.draft.isEmpty(),"changed connection before insert");
        f.bind(A);
        provider.process(working(f),MockProvider.Case.OK,result);
        Runnable staleJob = clock.job;
        provider.cancel(); f.bind(null); staleJob.run();
        check(clock.job==null && f.draft.isEmpty() && !f.start(A),"unbind cancels even queued work");
        f.bind(A);
        for (var scenario: MockProvider.Case.values()) {
            provider.process(working(f),scenario,result);
            clock.job.run();
            if (scenario==MockProvider.Case.OK)
                check(f.state==DraftFlow.State.READY && !f.original.equals(f.draft),"mock preview distinguishes versions");
            else if(scenario==MockProvider.Case.STAGE)
                check(f.state==DraftFlow.State.READY && f.original.equals(f.draft) && !f.warning.isEmpty(),"null final keeps raw and warning");
            else
                check(f.state==DraftFlow.State.ERROR && !f.error.isEmpty() && !f.insert(A,fields::add),"mock "+scenario);
            f.cancel();
        }
        String raw = "Nero: GitHub руу 15:30-д push хийхгүй байж магадгүй, 15,000₮.";
        f.receive(working(f),A,raw,null,"translation_unavailable");
        check(f.draft.equals(raw) && f.warning.contains("Орчуулга"),"preserve mixed text, names, negation and uncertainty");
        check(f.insert(A,text -> !f.insert(A,fields::add)) && fields.size()==1,"reentrant commit blocked");
        f.receive(working(f),A,"\u00a0","  ",null);
        check(f.state==DraftFlow.State.ERROR,"nonbreaking space alone is empty");
        f.cancel();
        long revoked = working(f);
        f.bind(null);
        check(!ready(f,revoked,"late","late") && !f.insert(A,fields::add),"revoked session rejects late work");
    }
}
