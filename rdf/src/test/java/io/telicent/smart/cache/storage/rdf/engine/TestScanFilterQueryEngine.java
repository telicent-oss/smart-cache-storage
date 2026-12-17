/**
 * Copyright (C) Telicent Ltd
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.telicent.smart.cache.storage.rdf.engine;

import io.telicent.smart.cache.storage.labels.CachingLabelsStore;
import io.telicent.smart.cache.storage.labels.LabelsStore;
import io.telicent.smart.cache.storage.labels.MemoryLabelsStore;
import io.telicent.smart.cache.storage.rdf.AllNamedGraphs;
import io.telicent.smart.cache.storage.rdf.DatasetGraphLabelled;
import io.telicent.smart.cache.storage.rdf.LabelledDataset;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.collections4.Predicate;
import org.apache.commons.lang3.Strings;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.query.ARQ;
import org.apache.jena.query.Query;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.riot.out.NodeFmtLib;
import org.apache.jena.sparql.ARQConstants;
import org.apache.jena.sparql.algebra.Op;
import org.apache.jena.sparql.algebra.op.OpTable;
import org.apache.jena.sparql.algebra.optimize.Optimize;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.apache.jena.sparql.core.DatasetGraphFilteredView;
import org.apache.jena.sparql.core.Quad;
import org.apache.jena.sparql.engine.QueryEngineRegistry;
import org.apache.jena.sparql.engine.binding.Binding;
import org.apache.jena.sparql.exec.QueryExec;
import org.apache.jena.sparql.exec.QueryExecBuilder;
import org.apache.jena.sparql.expr.ExprList;
import org.apache.jena.sparql.expr.NodeValue;
import org.apache.jena.sparql.expr.aggregate.Accumulator;
import org.apache.jena.sparql.expr.aggregate.AggregateRegistry;
import org.apache.jena.sparql.function.Function;
import org.apache.jena.sparql.function.FunctionEnv;
import org.apache.jena.sparql.function.FunctionRegistry;
import org.apache.jena.sparql.exec.RowSet;
import org.apache.jena.sparql.function.library.leviathan.LeviathanConstants;
import org.apache.jena.sparql.util.Context;
import org.apache.jena.sparql.util.Symbol;
import org.apache.jena.sys.JenaSystem;
import org.apache.jena.system.Txn;
import org.apache.jena.tdb2.TDB2Factory;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import uk.org.webcompere.systemstubs.environment.EnvironmentVariables;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Stream;

import static org.mockito.Mockito.*;
import static org.testng.Assert.*;

/**
 * {@link ScanFilterQueryEngine} must give exactly the answers the view-based engines give, for every user, with union
 * default graph routing on and off, with an extra lifecycle-style filter layer, and it must not take over queries or
 * datasets it can't handle safely.
 */
@SuppressWarnings("java:S100")
public class TestScanFilterQueryEngine {

    static {
        JenaSystem.init();
    }

    private static final String NS = "https://example.org/";
    private static final int GRAPHS = 6, SUBJECTS = 12;

    /**
     * Graph labels: g0, g1 employee; g2 contractor; g3 either; g4 unlabelled (dataset default); g5 nobody
     */
    private static final String[] GRAPH_LABELS = {
            "employee", "employee", "contractor", "employee || contractor", null,
            "secret"
    };

    private static final List<String> USERS = List.of("employee", "contractor", "both", "nobody");

    private static final List<String> SAFE_QUERIES = List.of(
            "SELECT * { ?s ?p ?o }",
            "SELECT * { GRAPH ?g { ?s ?p ?o } }",
            "SELECT ?g { GRAPH ?g { } }",
            "SELECT * { GRAPH ?g { <" + NS + "s3> ?p ?o } }",
            "SELECT * { GRAPH <" + NS + "g2> { ?s ?p ?o } }",
            "SELECT * { GRAPH ?g { <" + NS + "s4> ?p ?o OPTIONAL { ?o ?p2 ?o2 } } }",
            "SELECT * { <" + NS + "s4> ?p ?o OPTIONAL { ?o ?p2 ?o2 } }",
            "ASK { GRAPH ?g { ?s <" + NS + "name> \"name-5-g5\" } }",
            "ASK { GRAPH <" + NS + "g5> { } }",
            "SELECT ?s { GRAPH ?g { ?s <" + NS + "name> ?n FILTER EXISTS { ?s <" + NS + "link> ?x } } }",
            "SELECT ?s { GRAPH ?g { ?s <" + NS + "name> ?n FILTER NOT EXISTS { ?s <" + NS + "secretLink> ?x } } }",
            "SELECT ?g (COUNT(*) AS ?n) { GRAPH ?g { ?s ?p ?o } } GROUP BY ?g",
            "SELECT (COUNT(*) AS ?n) { ?s ?p ?o }",
            "SELECT * { { GRAPH <" + NS + "g0> { ?s ?p ?o } } UNION { GRAPH <" + NS + "g2> { ?s ?p ?o } } }",
            "SELECT * { GRAPH ?g { ?s ?p ?o } MINUS { GRAPH ?g { ?s <" + NS + "link> ?x } } }",
            "SELECT ?s ?n { GRAPH ?g { ?s <" + NS + "name> ?n FILTER(STRSTARTS(?n, \"name-1\")) } } ORDER BY ?n LIMIT 5",
            "CONSTRUCT { ?s ?p ?o } WHERE { GRAPH ?g { ?s ?p ?o } }",
            "SELECT * { GRAPH ?g { ?s <" + NS + "link>/<" + NS + "name> ?n } }",
            "SELECT * { GRAPH ?g { ?s ^<" + NS + "link> ?x } }",
            "SELECT ?x { ?s ?p ?o . BIND(COALESCE(?o, ?p, ?s) AS ?x) }"
    );

    /**
     * Queries the engine must refuse (they'd read data outside TDB2's filtered scans)
     */
    private static final List<String> UNSAFE_QUERIES = List.of(
            "SELECT * { GRAPH ?g { ?s <" + NS + "link>+ ?o } }",
            "SELECT * { ?s <" + NS + "link>* ?o }",
            "SELECT * { GRAPH ?g { ?s (<" + NS + "link>|<" + NS + "name>) ?o } }",
            "PREFIX list: <http://jena.apache.org/ARQ/list#> SELECT * { ?s list:member ?o }",
            "SELECT * { SERVICE <http://example.org/sparql> { ?s ?p ?o } }",
            "SELECT * { ?s ?p ?o FILTER(<http://example.org/fn>(?o)) }",
            "SELECT * FROM <" + NS + "g0> { ?s ?p ?o }",
            // The walker doesn't look inside aggregate arguments: the path is only found if they're walked explicitly
            "SELECT (SUM(IF(EXISTS { GRAPH <" + NS + "g5> { <" + NS + "s0> <" + NS + "link>+ ?o } }, 1, 0)) AS ?n) {}",
            "SELECT (COUNT(?x) AS ?n) { VALUES ?x { 1 } } HAVING (SUM(IF(EXISTS { ?s <" + NS + "link>* ?o }, 1, 0)) > 0)",
            // CALL invokes an extension function dynamically, by IRI
            "PREFIX lfn: <" + LeviathanConstants.LeviathanFunctionLibraryURI + "> SELECT * { ?s ?p ?o FILTER(lfn:factorial(?o) > 10000) }",
            "SELECT * { ?s ?p ?o FILTER(CALL(<http://example.org/fn>, ?o)) }",
            "SELECT * { BIND(CALL(STR(?s)) AS ?x) }");

    private DatasetGraphLabelled dsgAuthz;
    private final Map<String, List<Long>> allowedLabels = new HashMap<>();

    @BeforeMethod
    void setup() {
        // Other tests unregister the union engine; the baseline needs it, and the scan engine in front of it
        UnionGraphQueryEngine.register();
        ScanFilterQueryEngine.register();
        if (dsgAuthz == null) {
            build();
        }
    }

    @AfterMethod
    void teardown() {
        ScanFilterQueryEngine.enabledCheck = ScanFilterQueryEngine::configuredEnabled;
        UnionGraphQueryEngine.routingCheck =
                () -> Boolean.parseBoolean(System.getenv(UnionGraphQueryEngine.ENV_ROUTE_TO_NAMED_GRAPHS));
    }

    private static Node uri(String local) {
        return NodeFactory.createURI(NS + local);
    }

    private void build() {
        LabelsStore labels = new CachingLabelsStore(new MemoryLabelsStore(), 250);
        this.dsgAuthz = new LabelledDataset(labels, "employee".getBytes(StandardCharsets.UTF_8));
        List<Quad> quads = new ArrayList<>();
        for (int g = 0; g < GRAPHS; g++) {
            Node graph = uri("g" + g);
            for (int s = 0; s < SUBJECTS; s++) {
                Node subject = uri("s" + s);
                quads.add(Quad.create(graph, subject, uri("name"),
                                      NodeFactory.createLiteralString("name-" + s + "-g" + g)));
                quads.add(Quad.create(graph, subject, uri("link"), uri("s" + ((s + 1) % SUBJECTS))));
                if (s % 4 == 0) {
                    quads.add(Quad.create(graph, subject, uri("secretLink"), uri("s" + ((s + 5) % SUBJECTS))));
                }
            }
        }
        for (int s = 0; s < SUBJECTS; s += 3) {
            quads.add(Quad.create(Quad.defaultGraphIRI, uri("s" + s), uri("name"),
                                  NodeFactory.createLiteralString("default-" + s)));
        }
        Txn.executeWrite(dsgAuthz, () -> quads.forEach(dsgAuthz::add));
        for (Quad q : quads) {
            String label;
            if (q.isDefaultGraph()) {
                label = "employee";
            } else {
                int g = Integer.parseInt(q.getGraph().getURI().substring((NS + "g").length()));
                label = GRAPH_LABELS[g];
                // Per-triple variation inside a graph: secret links need clearance
                if (q.getPredicate().equals(uri("secretLink"))) {
                    label = "secret";
                }
            }
            if (label != null) {
                long labelId = labels.idForLabel(label.getBytes(StandardCharsets.UTF_8));
                labels.setLabel(NodeFmtLib.strNQ(q).getBytes(StandardCharsets.UTF_8), labelId);
            }
        }

        long employeeLabel = labels.idForLabel("employee".getBytes(StandardCharsets.UTF_8));
        long contractorLabel = labels.idForLabel("contractor".getBytes(StandardCharsets.UTF_8));
        long employeeOrContractorLabel = labels.idForLabel("employee || contractor".getBytes(StandardCharsets.UTF_8));
        CollectionUtils.addAll(this.allowedLabels.computeIfAbsent("employee", k -> new ArrayList<>()), employeeLabel);
        CollectionUtils.addAll(this.allowedLabels.computeIfAbsent("contractor", k -> new ArrayList<>()),
                               contractorLabel, employeeOrContractorLabel);
        CollectionUtils.addAll(this.allowedLabels.computeIfAbsent("both", k -> new ArrayList<>()), employeeLabel,
                               contractorLabel, employeeOrContractorLabel);
        this.allowedLabels.computeIfAbsent("nobody", k -> new ArrayList<>());
    }

    private DatasetGraph requestDataset(String user) {
        return requestDataset(user, new AllNamedGraphs(this.dsgAuthz));
    }

    private DatasetGraph requestDataset(String user, Collection<Node> visibleGraphs) {
        List<Long> allowedLabelsForUser = this.allowedLabels.getOrDefault(user, Collections.emptyList());
        Predicate<Quad> quadFilter = q -> {
            byte[] label = this.dsgAuthz.labelForQuad(q);
            if (label != null) {
                long labelId = this.dsgAuthz.labelsStore().map(l -> l.idForLabel(label)).orElse(-1L);
                return allowedLabelsForUser.contains(labelId);
            } else {
                long defaultLabelId =
                        this.dsgAuthz.labelsStore().map(l -> l.idForLabel(this.dsgAuthz.defaultLabel())).orElse(-1L);
                return allowedLabelsForUser.contains(defaultLabelId);
            }
        };
        // NB - ScanFilterableView and ScanFilterQueryEngine only works when the wrapped DatasetGraph is a TDB2 backed dataset so have to
        //      copy the data into a TDB2 backed dataset for these tests
        DatasetGraph tdb2 = TDB2Factory.createDataset().asDatasetGraph();
        Txn.executeWrite(tdb2, () -> Txn.executeRead(this.dsgAuthz, () -> this.dsgAuthz.stream().forEach(tdb2::add)));

        return new ScanFilterableView(tdb2, quadFilter, visibleGraphs);
    }

    /**
     * Runs a query and returns a canonical, order-independent form of its answer, and which engine ran it
     */
    private static String run(DatasetGraph dsg, String queryString) {
        return run(dsg, queryString, null);
    }

    /**
     * As {@link #run(DatasetGraph, String)}, with extra execution context settings (maybe null)
     */
    private static String run(DatasetGraph dsg, String queryString, Context cxt) {
        Query query = QueryFactory.create(queryString);
        return Txn.calculateRead(dsg, () -> {
            QueryExecBuilder builder = QueryExec.dataset(dsg).query(query);
            if (cxt != null) {
                builder.context(cxt);
            }
            try (QueryExec exec = builder.build()) {
                if (query.isAskType()) {
                    return "ASK " + exec.ask();
                }
                if (query.isConstructType()) {
                    List<String> triples = new ArrayList<>();
                    exec.construct().find().forEachRemaining((Triple t) -> triples.add(t.toString()));
                    Collections.sort(triples);
                    return triples.toString();
                }
                RowSet rows = exec.select();
                List<String> out = new ArrayList<>();
                List<String> lines = new ArrayList<>();
                while (rows.hasNext()) {
                    Binding b = rows.next();
                    List<String> cells = new ArrayList<>();
                    b.vars().forEachRemaining(v -> cells.add(v + "=" + b.get(v)));
                    Collections.sort(cells);
                    lines.add(String.join(" ", cells));
                }
                if (query.hasOrderBy()) {
                    out.addAll(lines);
                } else {
                    Collections.sort(lines);
                    out.addAll(lines);
                }
                return out.size() + " rows " + out;
            }
        });
    }

    private static boolean scanEngineChosen(DatasetGraph dsg, String queryString) {
        return scanEngineChosen(dsg, queryString, Context.emptyContext());
    }

    private static boolean scanEngineChosen(DatasetGraph dsg, String queryString, Context cxt) {
        return QueryEngineRegistry.findFactory(QueryFactory.create(queryString), dsg, cxt) ==
                ScanFilterQueryEngine.getFactory();
    }

    @DataProvider(name = "cases")
    public static Object[][] cases() {
        List<Object[]> args = new ArrayList<>();
        for (boolean route : new boolean[] { true, false }) {
            for (String user : USERS) {
                for (String q : SAFE_QUERIES) {
                    args.add(new Object[] { route, user, q });
                }
            }
        }
        return args.toArray(new Object[0][]);
    }

    @Test(dataProvider = "cases", description = "route={0} user={2} {3}")
    void givenSafeQuery_whenRunInTheScan_thenSameAnswerAsTheView(boolean route, String user,
                                                                 String query) {
        UnionGraphQueryEngine.routingCheck = () -> route;
        DatasetGraph dsg = requestDataset(user);

        ScanFilterQueryEngine.enabledCheck = () -> false;
        String expected = run(dsg, query);
        if (!route && query.contains("{ }")) {
            // Without union routing, today's view reveals the names of graphs the user can't see through an empty
            // GRAPH pattern; the scan engine applies the routing-mode rule (visible only if some quad is visible)
            UnionGraphQueryEngine.routingCheck = () -> true;
            expected = run(dsg, query);
            UnionGraphQueryEngine.routingCheck = () -> false;
        }

        ScanFilterQueryEngine.enabledCheck = () -> true;
        assertTrue(scanEngineChosen(dsg, query), "Scan engine should handle: " + query);
        String actual = run(dsg, query);

        assertEquals(expected, actual);
    }

    @Test(dataProvider = "cases", description = "route={0} user={2} {3}")
    void givenSafeQuery_whenScanEngineNotRegistered_thenNotUsed(boolean route, String user,
                                                                String query) {
        // Given and When
        ScanFilterQueryEngine.unregister();
        DatasetGraph dsg = requestDataset(user);

        // Then
        assertFalse(scanEngineChosen(dsg, query),
                    "Scan engine not registered so should not be selected for query: " + query);
    }

    @Test
    void givenUnsafeQueries_whenEnabled_thenScanEngineDeclinesAndAnswersAreUnchanged() {
        UnionGraphQueryEngine.routingCheck = () -> true;
        for (String user : USERS) {
            DatasetGraph dsg = requestDataset(user);
            for (String q : UNSAFE_QUERIES) {
                ScanFilterQueryEngine.enabledCheck = () -> true;
                assertFalse(scanEngineChosen(dsg, q), "Scan engine must decline: " + q);
                if (q.contains("SERVICE") || q.contains("example.org/fn") || q.contains("CALL(")) {
                    continue; // not executable offline; declining is what matters
                }
                String withScan = run(dsg, q);
                ScanFilterQueryEngine.enabledCheck = () -> false;
                assertEquals(run(dsg, q), withScan, q);
            }
        }
    }

    @Test
    void givenTheFilterHidesData_whenRunInTheScan_thenHiddenDataStaysHidden() {
        UnionGraphQueryEngine.routingCheck = () -> true;
        ScanFilterQueryEngine.enabledCheck = () -> true;
        // Nobody may see g5, or any secretLink
        for (String user : USERS) {
            DatasetGraph dsg = requestDataset(user);
            assertEquals(run(dsg, "ASK { GRAPH <" + NS + "g5> { ?s ?p ?o } }"), "ASK false", user);
            assertEquals(run(dsg, "ASK { GRAPH ?g { ?s <" + NS + "secretLink> ?o } }"), "ASK false", user);
            assertEquals(run(dsg, "SELECT ?g { GRAPH ?g { } FILTER(?g = <" + NS + "g5>) }"), "0 rows []", user);
        }
        // The contractor sees g2 and g3 only, and not the default graph's employee-only data
        assertEquals(run(requestDataset("contractor"), "SELECT ?g { GRAPH ?g { } }"),
                     "2 rows [?g=" + NS + "g2, ?g=" + NS + "g3]");
    }

    @Test
    public void givenNoVisibleGraphs_whenQueried_thenNothingReturned() {
        // Given
        UnionGraphQueryEngine.routingCheck = () -> true;
        ScanFilterQueryEngine.enabledCheck = () -> true;

        // When and Then
        // Nothing from the default graph is seen because union graph mode is used BUT as we've made no graphs visible
        // it is effectively empty
        for (String user : USERS) {
            assertEquals(run(requestDataset(user, Collections.emptyList()), "SELECT ?o WHERE { ?s ?p ?o }"), "0 rows []");
        }
    }

    @Test
    public void givenSomeVisibleGraphs_whenQueried_thenOnlyVisibleGraphDataReturned() {
        // Given
        UnionGraphQueryEngine.routingCheck = () -> true;
        ScanFilterQueryEngine.enabledCheck = () -> true;
        DatasetGraph dsg = requestDataset("employee", List.of(uri("g0")));

        // When and Then
        // Nothing from the default graph is seen because union graph mode is used BUT as we've made no graphs visible
        // it is effectively empty
        assertTrue(Strings.CI.startsWith(run(dsg, "SELECT DISTINCT ?s WHERE { ?s ?p ?o }"), "12 rows"));
    }

    @Test
    public void givenSomeVisibleGraphsWhereSecurityFiltersContents_whenQueried_thenNothingReturned() {
        // Given
        UnionGraphQueryEngine.routingCheck = () -> true;
        ScanFilterQueryEngine.enabledCheck = () -> true;

        // When and Then
        // Nothing from g5 is seen as even though it is a visible graph the security labels on it prevent any user
        // from seeing it
        for (String user : USERS) {
            assertEquals(run(requestDataset(user, List.of(uri("g5"))), "SELECT ?o WHERE { ?s ?p ?o }"), "0 rows []");
        }
    }

    /**
     * Path over data nobody may see (g5), inside an aggregate: the scan engine must not answer this
     */
    private static final String AGGREGATE_OVER_HIDDEN_PATH =
            "SELECT (SUM(IF(EXISTS { GRAPH <" + NS + "g5> { <" + NS + "s0> <" + NS + "link>+ ?o } }, 1, 0)) AS ?visible) WHERE {}";

    @Test
    void givenPathInsideAggregate_whenEnabled_thenHiddenDataStaysHidden() {
        UnionGraphQueryEngine.routingCheck = () -> true;
        for (String user : USERS) {
            DatasetGraph dsg = requestDataset(user);
            ScanFilterQueryEngine.enabledCheck = () -> false;
            String expected = run(dsg, AGGREGATE_OVER_HIDDEN_PATH);
            assertTrue(expected.contains("?visible=\"0\""), "View should hide g5 from " + user + ": " + expected);

            ScanFilterQueryEngine.enabledCheck = () -> true;
            assertEquals(expected, run(dsg, AGGREGATE_OVER_HIDDEN_PATH), "Hidden data leaked to " + user);
            assertFalse(scanEngineChosen(dsg, AGGREGATE_OVER_HIDDEN_PATH), "Scan engine must decline for " + user);
        }
    }

    private static final String PROBE_FUNCTION = "urn:test:probeHiddenGraph";
    private static final String PROBE_AGGREGATE = "urn:test:probeHiddenGraphAgg";

    /**
     * Whether the dataset handed to extension code contains anything from g5, which nobody may see
     */
    private static boolean seesHiddenGraph(FunctionEnv env) {
        return env.getDataset().contains(uri("g5"), Node.ANY, Node.ANY, Node.ANY);
    }

    /**
     * An extension function that reads the dataset it is given, as any extension function may
     */
    public static class HiddenGraphProbe implements Function {
        @Override
        public void build(String uri, ExprList args, Context context) {
            // This test probe needs no argument validation or initialization; exec only inspects the dataset.
        }

        @Override
        public NodeValue exec(Binding binding, ExprList args, String uri, FunctionEnv env) {
            return NodeValue.makeBoolean(seesHiddenGraph(env));
        }
    }

    @Test
    void givenCallToExtensionFunction_whenEnabled_thenFunctionDoesNotSeeHiddenData() {
        FunctionRegistry.get().put(PROBE_FUNCTION, HiddenGraphProbe.class);
        try {
            UnionGraphQueryEngine.routingCheck = () -> true;
            String query = "ASK { FILTER(CALL(<" + PROBE_FUNCTION + ">)) }";
            for (String user : USERS) {
                DatasetGraph dsg = requestDataset(user);
                ScanFilterQueryEngine.enabledCheck = () -> false;
                assertEquals(run(dsg, query), "ASK false", "View should hide g5 from " + user);

                ScanFilterQueryEngine.enabledCheck = () -> true;
                assertEquals(run(dsg, query), "ASK false", "Hidden data leaked to " + user);
                assertFalse(scanEngineChosen(dsg, query), "Scan engine must decline CALL for " + user);
            }
        } finally {
            FunctionRegistry.get().remove(PROBE_FUNCTION);
        }
    }

    @Test
    void givenCustomAggregate_whenEnabled_thenAggregateDoesNotSeeHiddenData() {
        // A custom aggregate's accumulator also gets the FunctionEnv, and so the dataset
        AggregateRegistry.register(PROBE_AGGREGATE, (agg, distinct) -> new Accumulator() {
            private boolean seen;

            @Override
            public void accumulate(Binding binding, FunctionEnv env) {
                seen |= seesHiddenGraph(env);
            }

            @Override
            public NodeValue getValue() {
                return NodeValue.makeBoolean(seen);
            }
        });
        try {
            UnionGraphQueryEngine.routingCheck = () -> true;
            String query = "SELECT (<" + PROBE_AGGREGATE + ">(?x) AS ?leak) { VALUES ?x { 1 } }";
            for (String user : USERS) {
                DatasetGraph dsg = requestDataset(user);
                ScanFilterQueryEngine.enabledCheck = () -> false;
                String expected = run(dsg, query);
                assertTrue(expected.contains("?leak=\"false\""), "View should hide g5 from " + user + ": " + expected);

                ScanFilterQueryEngine.enabledCheck = () -> true;
                assertEquals(expected, run(dsg, query), "Hidden data leaked to " + user);
                assertFalse(scanEngineChosen(dsg, query), "Scan engine must decline custom aggregates for " + user);
            }
        } finally {
            AggregateRegistry.unregister(PROBE_AGGREGATE);
        }
    }

    /**
     * Simple paths are only safe once the standard optimiser has flattened them into plain patterns
     */
    private static final List<String> SIMPLE_PATH_QUERIES = List.of(
            "SELECT * { GRAPH ?g { ?s <" + NS + "link>/<" + NS + "name> ?n } }",
            "SELECT * { GRAPH ?g { ?s ^<" + NS + "link> ?x } }");

    /**
     * Execution settings under which the engine's optimiser leaves simple paths as OpPath
     */
    @DataProvider(name = "pathPreservingContexts")
    public static Object[][] pathPreservingContexts() {
        Context optimizationOff = new Context();
        optimizationOff.set(ARQ.optimization, false);
        Context noOptimizer = new Context();
        noOptimizer.set(ARQConstants.sysOptimizerFactory, Optimize.noOptimizationFactory);
        return SIMPLE_PATH_QUERIES.stream().flatMap(q -> Stream.of(
                new Object[] { "ARQ.optimization=false", optimizationOff, q },
                new Object[] { "sysOptimizerFactory=none", noOptimizer, q })).toArray(Object[][]::new);
    }

    @Test(dataProvider = "pathPreservingContexts")
    void givenExecutionContextKeepsPaths_whenEnabled_thenScanEngineDeclinesAndViewAnswers(String setting, Context cxt,
                                                                                          String query) {
        UnionGraphQueryEngine.routingCheck = () -> true;
        for (String user : USERS) {
            DatasetGraph dsg = requestDataset(user);
            ScanFilterQueryEngine.enabledCheck = () -> false;
            String expected = run(dsg, query, cxt);

            ScanFilterQueryEngine.enabledCheck = () -> true;
            // Must fall back to the view, not fail
            assertEquals(expected, run(dsg, query, cxt), user);
            assertFalse(scanEngineChosen(dsg, query, cxt), "Scan engine must decline with " + setting + ": " + query);
            // With default settings the same query is still run in the scan
            assertTrue(scanEngineChosen(dsg, query), "Scan engine should handle by default: " + query);
        }
    }

    @Test
    void givenDisabled_whenQuerying_thenScanEngineDeclines() {
        ScanFilterQueryEngine.enabledCheck = () -> false;
        assertFalse(scanEngineChosen(requestDataset("employee"), "SELECT * { ?s ?p ?o }"));
    }

    @Test
    void givenOtherFilteredViewInTheStack_whenQuerying_thenScanEngineDeclines() {
        ScanFilterQueryEngine.enabledCheck = () -> true;
        DatasetGraph view = requestDataset("employee");
        DatasetGraph wrapped = new DatasetGraphFilteredView(view, q -> true, List.of());
        assertFalse(scanEngineChosen(wrapped, "SELECT * { ?s ?p ?o }"));
        DatasetGraph overUnknown = new ScanFilterableView(new DatasetGraphFilteredView(dsgAuthz, q -> true,
                                                                                       List.of()), null, List.of());
        assertFalse(scanEngineChosen(overUnknown, "SELECT * { ?s ?p ?o }"));
    }

    @Test
    void givenNonTdb2Data_whenQuerying_thenScanEngineDeclines() {
        ScanFilterQueryEngine.enabledCheck = () -> true;
        DatasetGraph mem = org.apache.jena.sparql.core.DatasetGraphFactory.createTxnMem();
        assertFalse(scanEngineChosen(new ScanFilterableView(mem, null, List.of()), "SELECT * { ?s ?p ?o }"));
    }

    @Test
    public void givenNullQuery_whenCheckingScanSafety_thenFalse() {
        // Given, When and Then
        assertFalse(ScanFilterQueryEngine.isScanSafe(null, null));
    }

    @Test
    public void givenQueryWithDatasetDescription_whenCheckingScanSafety_thenFalse() {
        // Given
        Query query = mock(Query.class);
        when(query.hasDatasetDescription()).thenReturn(true);

        // When and Then
        assertFalse(ScanFilterQueryEngine.isScanSafe(query, null));
    }

    @Test(expectedExceptions = IllegalArgumentException.class)
    public void givenInvalidDataset_whenCreatingPlan_thenIllegalArgument() {
        // Given
        DatasetGraph dsg = new ScanFilterableView(DatasetGraphFactory.empty(), null, Collections.emptyList());

        // When and Then
        ScanFilterQueryEngine.getFactory().create((Query) null, dsg, null, null);
    }

    @Test
    public void givenAlgebra_whenAskedToAccept_thenFalse() {
        // Given
        Op op = OpTable.unit();

        // When and Then
        assertFalse(ScanFilterQueryEngine.getFactory().accept(op, DatasetGraphFactory.empty(), null));
    }

    @Test(expectedExceptions = UnsupportedOperationException.class)
    public void givenAlgebra_whenCreatingPlan_thenUnsupported() {
        // Given
        Op op = OpTable.unit();

        // When and Then
        ScanFilterQueryEngine.getFactory().create(op, DatasetGraphFactory.empty(), null, null);
    }

    @Test
    public void givenContext_whenCreatingEngineContext_thenContextCopied() {
        // Given
        Symbol test = Symbol.create("urn:test:symbol");
        Context context = new Context();
        context.set(test, true);

        // When
        Context engineContext = ScanFilterQueryEngine.engineContext(context);

        // Then
        assertNotSame(engineContext, context);
        assertTrue(engineContext.isTrue(test));
    }

    @Test
    public void givenNullContext_whenCreatingEngineContext_thenARQGlobalContextCopied() {
        // Given and When
        assertNotNull(ARQ.getContext());
        Context engineContext = ScanFilterQueryEngine.engineContext(null);

        // Then
        assertNotSame(engineContext, ARQ.getContext());
    }

    @DataProvider(name = "configurations")
    public static Object[][] configurations() {
        return new Object[][] {
                { null, null, true },
                { "false", null, false },
                { "true", null, true },
                { null, "true", true },
                { null, "false", false },
                // Both MUST be true to enable
                { "false", "true", false },
                { "true", "false", false },
                { "true", "true", true }
        };
    }

    @Test(dataProvider = "configurations")
    public void givenConfiguration_whenCheckingScanFilteringEnabled_thenAsExpected(String envValue, String sysPropValue,
                                                                                   boolean enabled) throws
            Exception {
        // Given
        Properties origSysProps = System.getProperties();
        try {
            Properties testSysProps = new Properties(origSysProps);
            if (sysPropValue != null) {
                testSysProps.put(ScanFilterQueryEngine.PROP_SCAN_FILTER, sysPropValue);
            }
            System.setProperties(testSysProps);
            if (envValue != null) {
                EnvironmentVariables env = new EnvironmentVariables(ScanFilterQueryEngine.ENV_SCAN_FILTER, envValue);
                env.execute(() -> {
                    assertEquals(ScanFilterQueryEngine.configuredEnabled(), enabled);
                });
            } else {
                assertEquals(ScanFilterQueryEngine.configuredEnabled(), enabled);
            }

        } finally {
            System.setProperties(origSysProps);
        }
    }
}
