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
import io.telicent.smart.cache.storage.rdf.DatasetGraphFilteredUnionView;
import io.telicent.smart.cache.storage.rdf.DatasetGraphLabelled;
import io.telicent.smart.cache.storage.rdf.LabelledDataset;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.query.Query;
import org.apache.jena.rdfpatch.RDFChanges;
import org.apache.jena.rdfpatch.system.DatasetGraphChanges;
import org.apache.jena.riot.out.NodeFmtLib;
import org.apache.jena.sparql.algebra.Op;
import org.apache.jena.sparql.algebra.op.OpTable;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.apache.jena.sparql.core.DatasetGraphFilteredView;
import org.apache.jena.sparql.core.DatasetGraphZero;
import org.apache.jena.sparql.core.Quad;
import org.apache.jena.sparql.engine.Plan;
import org.apache.jena.sparql.engine.QueryEngineFactory;
import org.apache.jena.sparql.engine.QueryEngineRegistry;
import org.apache.jena.sparql.engine.binding.Binding;
import org.apache.jena.sparql.exec.QueryExec;
import org.apache.jena.sparql.exec.QueryExecDatasetBuilder;
import org.apache.jena.sparql.util.Context;
import org.apache.jena.sys.JenaSystem;
import org.apache.jena.system.Txn;
import org.apache.jena.system.buffering.BufferingDatasetGraph;
import org.apache.jena.tdb2.TDB2Factory;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static org.mockito.Mockito.mock;
import static org.testng.Assert.*;

@SuppressWarnings("java:S5786")
public class TestUnionGraphQueryEngine {

    static {
        JenaSystem.init();
    }

    private static final String DEFAULT_GRAPH_QUERY = "SELECT * WHERE { ?s ?p ?o }";
    public static final byte[] EMPLOYEE_LABEL = "employee".getBytes(StandardCharsets.UTF_8);
    public static final byte[] EMPLOYEE_OR_CONTRACTOR_LABEL = "employee || contractor".getBytes(StandardCharsets.UTF_8);

    private DatasetGraphLabelled buildABACDataset() {
        return buildABACDataset(new MemoryLabelsStore(), "*");
    }

    private DatasetGraphLabelled buildABACDataset(LabelsStore labels, String defaultLabel) {
        return new LabelledDataset(labels, defaultLabel.getBytes(StandardCharsets.UTF_8));
    }

    protected static final org.apache.jena.graph.Node NG1 = NodeFactory.createURI("https://example.org/graph#1");
    private static final Quad QUAD_NG1 = Quad.create(NG1, NodeFactory.createURI("https://example.org/subject"),
                                                     NodeFactory.createURI("https://example.org/predicate"),
                                                     NodeFactory.createLiteralString("from-graph-1"));
    protected static final org.apache.jena.graph.Node NG2 = NodeFactory.createURI("https://example.org/graph#2");
    private static final Quad QUAD_NG2 = Quad.create(NG2, NodeFactory.createURI("https://example.org/subject"),
                                                     NodeFactory.createURI("https://example.org/predicate"),
                                                     NodeFactory.createLiteralString("from-graph-2"));
    private static final Quad QUAD_DEFAULT_GRAPH =
            Quad.create(Quad.defaultGraphIRI, NodeFactory.createURI("https://example.org/subject"),
                        NodeFactory.createURI("https://exampke.org/predicate"),
                        NodeFactory.createLiteralString("from-default-graph"));

    private static final Map<String, List<byte[]>> ALLOWED_LABELS =
            Map.of("u1", List.of(EMPLOYEE_LABEL, EMPLOYEE_OR_CONTRACTOR_LABEL), "u2",
                   List.of(EMPLOYEE_OR_CONTRACTOR_LABEL));

    /**
     * Populate base with two named-graph triples and one default-graph triple.
     */
    private void populateDataset(DatasetGraph base) {
        Txn.executeWrite(base, () -> {
            base.add(QUAD_NG1);
            base.add(QUAD_NG2);
            base.add(QUAD_DEFAULT_GRAPH);
        });
    }

    /**
     * Places a {@link DatasetGraphFilteredView} wrapper around the base dataset as ABAC filtering would normally do
     *
     * @param base   Base dataset
     * @param filter Security filter
     * @return Filtered view
     */
    private static DatasetGraphFilteredView createFilteredView(DatasetGraph base, Predicate<Quad> filter) {
        return new DatasetGraphFilteredView(base, filter, List.of(NG1, NG2));
    }

    private long countDefaultGraphResults(DatasetGraph dsg) {
        try (QueryExec qe = QueryExecDatasetBuilder.create().dataset(dsg).query(DEFAULT_GRAPH_QUERY).build()) {
            long count = 0;
            var rowSet = qe.select();
            while (rowSet.hasNext()) {
                rowSet.next();
                count++;
            }
            return count;
        }
    }

    @BeforeMethod
    public void setup() {
        UnionGraphQueryEngine.routingCheck = () -> true;
        UnionGraphQueryEngine.register();
    }

    @AfterMethod
    public void teardown() {
        UnionGraphQueryEngine.unregister();
        // Restore the real env-var reader
        UnionGraphQueryEngine.routingCheck =
                () -> Boolean.parseBoolean(System.getenv(UnionGraphQueryEngine.ENV_ROUTE_TO_NAMED_GRAPHS));
    }

    // ---- accept() / registration tests

    @Test
    void givenEnvVarTrue_whenCheckingQueryAccept_thenFactoryAcceptsFilteredView() {
        final DatasetGraph filteredView =
                new DatasetGraphFilteredView(DatasetGraphFactory.createTxnMem(), null, List.of());
        final QueryEngineFactory factory = UnionGraphQueryEngine.getFactory();
        assertTrue(factory.accept((Query) null, filteredView, null));
    }

    @Test
    void givenEnvVarTrue_whenCheckingOpAccept_thenFactoryAcceptsFilteredView() {
        final DatasetGraph filteredView =
                new DatasetGraphFilteredView(DatasetGraphFactory.createTxnMem(), null, List.of());
        final QueryEngineFactory factory = UnionGraphQueryEngine.getFactory();
        assertTrue(factory.accept((Op) null, filteredView, null));
    }

    @Test
    void givenEnvVarFalse_whenCheckingAccept_thenFactoryRejectsFilteredView() {
        final DatasetGraph filteredView =
                new DatasetGraphFilteredView(DatasetGraphFactory.createTxnMem(), null, List.of());
        UnionGraphQueryEngine.routingCheck = () -> false;
        final QueryEngineFactory factory = UnionGraphQueryEngine.getFactory();
        assertFalse(factory.accept((Query) null, filteredView, null));
        assertFalse(factory.accept((Op) null, filteredView, null));
    }

    @Test
    void givenEnvVarTrue_whenCheckingAccept_thenFactoryRejectsNonABACDataset() {
        final QueryEngineFactory factory = UnionGraphQueryEngine.getFactory();
        assertFalse(factory.accept((Query) null, DatasetGraphZero.create(), null));
    }

    @Test
    void givenEnvVarTrue_whenCheckingOpAccept_thenFactoryRejectsNonABACDataset() {
        final QueryEngineFactory factory = UnionGraphQueryEngine.getFactory();
        assertFalse(factory.accept((Op) null, DatasetGraphZero.create(), null));
    }

    @Test
    void givenEngine_whenCreatingOpPlan_thenPlanReturned() {
        final QueryEngineFactory factory = UnionGraphQueryEngine.getFactory();
        Plan plan = factory.create(OpTable.unit(), new DatasetGraphFilteredUnionView(DatasetGraphFactory.empty(), null,
                                                                                     Collections.emptyList()), null,
                                   null);
        assertNotNull(plan);
    }

    @Test
    void givenRegisteredEngine_whenCheckingRegistry_thenFactoryIsPresent() {
        assertTrue(QueryEngineRegistry.containsFactory(UnionGraphQueryEngine.getFactory()));
    }

    @Test
    void givenEngineRegisteredTwice_whenCheckingRegistry_thenOnlyOneEntryExists() {
        UnionGraphQueryEngine.register();
        UnionGraphQueryEngine.register();
        final long count = QueryEngineRegistry.get()
                                              .factories()
                                              .stream()
                                              .filter(f -> f == UnionGraphQueryEngine.getFactory())
                                              .count();
        assertEquals(count, 1);
    }

    @Test
    void givenUnregisteredEngine_whenCheckingRegistry_thenFactoryIsAbsent() {
        UnionGraphQueryEngine.unregister();
        assertFalse(QueryEngineRegistry.containsFactory(UnionGraphQueryEngine.getFactory()));
    }

    // ---- Functional tests

    @Test
    void givenEnvVarTrue_whenQueryingDefaultGraph_thenUnionOfNamedGraphsIsReturned() {
        // Given
        final DatasetGraphLabelled dsg = buildABACDataset();
        populateDataset(dsg);

        // Simulate the filtered view produced after ABAC security evaluation,
        // exposing the two named graphs with no additional quad filter.
        final DatasetGraph filteredView = createFilteredView(dsg, null);

        // When / Then: sees from-g1 + from-g2 (named graph union), not from-default
        assertEquals(countDefaultGraphResults(filteredView), 2);
    }

    @Test
    void givenEnvVarFalse_whenQueryingDefaultGraph_thenOnlyDefaultGraphIsReturned() {
        // Given: env var off — factory declines, QueryEngineMain handles the query
        UnionGraphQueryEngine.routingCheck = () -> false;
        final DatasetGraphLabelled dsg = buildABACDataset();
        populateDataset(dsg);

        // When / Then: standard engine sees only the default graph triple
        assertEquals(countDefaultGraphResults(dsg), 1);
    }

    // ---- Complex Functional Tests
    //      Tests for interaction between this and other systems, in particular how different layers of DatasetGraph
    //      wrapping affect QueryEngineFactory behaviour and union default graph mode

    /**
     * Creates an in-memory labels store with some labels for each of our test quads
     *
     * @return Labels store
     */
    private static LabelsStore createLabelsStore() {
        LabelsStore labels = new CachingLabelsStore(new MemoryLabelsStore(), 250);
        long employeeLabel = labels.idForLabel(EMPLOYEE_LABEL);
        long employeeOrContractorLabel = labels.idForLabel(EMPLOYEE_OR_CONTRACTOR_LABEL);
        labels.setLabel(NodeFmtLib.strNQ(QUAD_DEFAULT_GRAPH).getBytes(StandardCharsets.UTF_8), employeeLabel);
        labels.setLabel(NodeFmtLib.strNQ(QUAD_NG1).getBytes(StandardCharsets.UTF_8), employeeLabel);
        labels.setLabel(NodeFmtLib.strNQ(QUAD_NG2).getBytes(StandardCharsets.UTF_8), employeeOrContractorLabel);
        return labels;
    }

    /**
     * Creates an ABAC security filter for a given user
     *
     * @param dsg  ABAC dataset
     * @param user User
     * @return Security label filter
     */
    private static Predicate<Quad> filterForUser(DatasetGraphLabelled dsg, String user) {
        List<byte[]> allowedLabelsForUser = ALLOWED_LABELS.getOrDefault(user, Collections.emptyList());
        return q -> {
            byte[] label = dsg.labelForQuad(q);
            if (label == null) {
                label = dsg.defaultLabel();
            }
            byte[] finalLabel = label;
            return allowedLabelsForUser.stream().anyMatch(l -> Arrays.equals(l, finalLabel));
        };
    }

    @Test
    void givenAbacFiltering_whenQueryingUnionDefaultGraph_thenAccessibleTriplesReturned() {
        // Given
        LabelsStore labels = createLabelsStore();
        final DatasetGraphLabelled dsg = buildABACDataset(labels, "!");
        populateDataset(dsg);
        Predicate<Quad> filterU1 = filterForUser(dsg, "u1");
        Predicate<Quad> filterU2 = filterForUser(dsg, "u2");
        Predicate<Quad> filterU3 = filterForUser(dsg, "u3");

        // When
        final DatasetGraph filteredViewU1 = createFilteredView(dsg, filterU1);
        final DatasetGraph filteredViewU2 = createFilteredView(dsg, filterU2);
        final DatasetGraph filteredViewU3 = createFilteredView(dsg, filterU3);

        // Then
        assertEquals(countDefaultGraphResults(filteredViewU1), 2);
        assertEquals(countDefaultGraphResults(filteredViewU2), 1);
        assertEquals(countDefaultGraphResults(filteredViewU3), 0);
    }

    @Test
    void givenAbacFilteringPlusAdditionalWrapping_whenQueryingUnionDefaultGraph_thenAccessibleTriplesReturned() {
        // Given
        LabelsStore labels = createLabelsStore();
        final DatasetGraphLabelled dsg = buildABACDataset(labels, "!");
        populateDataset(dsg);
        Predicate<Quad> filterU1 = filterForUser(dsg, "u1");
        Predicate<Quad> filterU2 = filterForUser(dsg, "u2");
        RDFChanges changes = mock(RDFChanges.class);

        // When
        final DatasetGraph filteredViewU1 = createFilteredView(dsg, filterU1);
        final DatasetGraph filteredViewU2 = createFilteredView(dsg, filterU2);

        // Then
        assertEquals(countDefaultGraphResults(new DatasetGraphChanges(filteredViewU1, changes)), 2);
        assertEquals(countDefaultGraphResults(new DatasetGraphChanges(filteredViewU2, changes)), 1);
    }

    /**
     * Places a {@link DatasetGraphFilteredUnionView} wrapper around the base dataset as ABAC filtering would normally
     * do
     *
     * @param base   Base dataset
     * @param filter Security filter
     * @return Filtered view
     */
    private static DatasetGraphFilteredUnionView createFilteredUnionView(DatasetGraph base, Predicate<Quad> filter) {
        return new DatasetGraphFilteredUnionView(base, filter, List.of(NG1, NG2));
    }

    /**
     * Applies a more complex wrapping to the given dataset
     * <p>
     * More specifically this wraps it in a {@link BufferingDatasetGraph} which is not a
     * {@link org.apache.jena.sparql.core.DatasetGraphWrapper}.  This causes our {@link UnionGraphQueryEngine} not to
     * kick in directly, or via Jena's {@link org.apache.jena.sparql.engine.QueryEngineFactoryWrapper} which unwraps
     * things to determine the right query engine to use.  As a result when this wrapping is applied the union default
     * graph mode can fail to function due to how various {@code find()} calls are routed through the wrapped dataset
     * hierarchy.  Therefore, the choice of the dataset to wrap can impact behaviour hence why our
     * {@link DatasetGraphFilteredUnionView} exists.
     * </p>
     *
     * @param dataset Dataset
     * @param changes RDF Changes
     * @return Complex wrapped dataset
     */
    private static DatasetGraph complexWrapping(DatasetGraph dataset, RDFChanges changes) {
        return new DatasetGraphChanges(new BufferingDatasetGraph(dataset), changes);
    }

    @Test
    void givenAbacFilteringPlusComplexWrapping_whenQueryingRealDefaultGraph_thenOnlyRealDefaultGraphTriplesSeen() {
        // Given
        LabelsStore labels = createLabelsStore();
        final DatasetGraphLabelled dsg = buildABACDataset(labels, "!");
        populateDataset(dsg);
        Predicate<Quad> filterU1 = filterForUser(dsg, "u1");
        Predicate<Quad> filterU2 = filterForUser(dsg, "u2");
        RDFChanges changes = mock(RDFChanges.class);

        // When
        final DatasetGraph filteredViewU1 = createFilteredUnionView(dsg, filterU1);
        final DatasetGraph filteredViewU2 = createFilteredUnionView(dsg, filterU2);

        // Then
        // NB - Due to the layers of wrapping here our UnionQueryEngineFactory does not recognise this as an acceptable
        //      dataset and so doesn't apply.  Thus, the query only queries the real default graph and not the union
        //      default graph.  As a result expected counts are lower.
        assertEquals(countDefaultGraphResults(complexWrapping(filteredViewU1, changes)), 1);
        assertEquals(countDefaultGraphResults(complexWrapping(filteredViewU2, changes)), 0);
    }

    @Test
    void givenAbacFilteringPlusComplexWrappingAndCustomQueryEngine_whenQueryingUnionDefaultGraph_thenAccessibleTriplesReturned() {
        // Given
        LabelsStore labels = createLabelsStore();
        final DatasetGraphLabelled dsg = buildABACDataset(labels, "!");
        populateDataset(dsg);
        Predicate<Quad> filterU1 = filterForUser(dsg, "u1");
        Predicate<Quad> filterU2 = filterForUser(dsg, "u2");
        RDFChanges changes = mock(RDFChanges.class);
        QueryEngineFactory customQueryEngineFactory = new CustomQueryEngineFactory();
        try {
            QueryEngineRegistry.addFactory(customQueryEngineFactory);

            // When
            final DatasetGraph filteredViewU1 = createFilteredUnionView(dsg, filterU1);
            final DatasetGraph filteredViewU2 = createFilteredUnionView(dsg, filterU2);

            // Then
            // Here the custom query engine factory does accept this complex wrapping so the union default graph is used
            // and applies correctly so counts reflect the users expected union default graph views of the data
            assertEquals(countDefaultGraphResults(complexWrapping(filteredViewU1, changes)), 2);
            assertEquals(countDefaultGraphResults(complexWrapping(filteredViewU2, changes)), 1);
        } finally {
            QueryEngineRegistry.removeFactory(customQueryEngineFactory);
        }
    }

    @Test
    void givenAbacFilteringPlusComplexWrappingAndCustomQueryEngine_whenQueryingUnionDefaultGraphWithoutUnionView_thenNoTriplesReturned() {
        // Given
        LabelsStore labels = createLabelsStore();
        final DatasetGraphLabelled dsg = buildABACDataset(labels, "!");
        populateDataset(dsg);
        Predicate<Quad> filterU1 = filterForUser(dsg, "u1");
        Predicate<Quad> filterU2 = filterForUser(dsg, "u2");
        RDFChanges changes = mock(RDFChanges.class);
        QueryEngineFactory customQueryEngineFactory = new CustomQueryEngineFactory();
        try {
            QueryEngineRegistry.addFactory(customQueryEngineFactory);

            // When
            final DatasetGraph filteredViewU1 = createFilteredView(dsg, filterU1);
            final DatasetGraph filteredViewU2 = createFilteredView(dsg, filterU2);

            // Then
            // Due to limitations in how DatasetGraphFilteredView handles union default graph mode when using it
            // directly with complex wrapping queries can return no results.  This is because the quad filter sees the
            // "wrong" graph on the quads and so the filter falls back to the default label, which is !, and denies
            // access.
            assertEquals(countDefaultGraphResults(complexWrapping(filteredViewU1, changes)), 0);
            assertEquals(countDefaultGraphResults(complexWrapping(filteredViewU2, changes)), 0);
        } finally {
            QueryEngineRegistry.removeFactory(customQueryEngineFactory);
        }
    }

    // ---- Graph names over TDB2
    //      An empty GRAPH ?g { } pattern compiles to OpDatasetNames.  TDB2 registers its own OpExecutor in the dataset
    //      context, which the filtered view shares, and that executor casts the dataset to DatasetGraphTDB for this
    //      operator, so these tests use a TDB2 base rather than an in-memory one.

    private static final String GRAPH_NAMES_QUERY = "SELECT DISTINCT ?g { GRAPH ?g { } }";
    private static final String GRAPHS_WITH_DATA_QUERY = "SELECT DISTINCT ?g { GRAPH ?g { ?s ?p ?o } }";

    private static Set<String> graphNames(DatasetGraph dsg, String query) {
        return Txn.calculateRead(dsg, () -> {
            try (QueryExec qe = QueryExecDatasetBuilder.create().dataset(dsg).query(query).build()) {
                return qe.select().stream().map(b -> b.get("g").getURI()).collect(Collectors.toSet());
            }
        });
    }

    private static boolean askGraph(DatasetGraph dsg, org.apache.jena.graph.Node graph) {
        return Txn.calculateRead(dsg, () -> {
            try (QueryExec qe = QueryExecDatasetBuilder.create()
                                                       .dataset(dsg)
                                                       .query("ASK { GRAPH <" + graph.getURI() + "> { } }")
                                                       .build()) {
                return qe.ask();
            }
        });
    }


    private DatasetGraph asTdb2(DatasetGraph dsg) {
        DatasetGraph tdb2 = TDB2Factory.createDataset().asDatasetGraph();
        Txn.executeWrite(tdb2, () -> Txn.executeRead(dsg, () -> dsg.stream().forEach(tdb2::add)));
        return tdb2;
    }

    @Test
    void givenAbacFilteringOverTdb2_whenListingGraphNames_thenOnlyVisibleGraphsReturned() {
        // Given
        LabelsStore labels = createLabelsStore();
        final DatasetGraphLabelled dsg = buildABACDataset(labels, "!");
        populateDataset(dsg);

        for (String user : List.of("u1", "u2", "u3")) {
            // When
            final DatasetGraph view = createFilteredUnionView(asTdb2(dsg), filterForUser(dsg, user));

            // Then: the same graphs as asking for graphs that hold data the user can see
            assertEquals(graphNames(view, GRAPHS_WITH_DATA_QUERY), graphNames(view, GRAPH_NAMES_QUERY), user);
        }
    }

    @Test
    void givenAbacFilteringOverTdb2_whenListingGraphNames_thenExpectedGraphsPerUser() {
        // Given
        LabelsStore labels = createLabelsStore();
        final DatasetGraphLabelled dsg = buildABACDataset(labels, "!");
        populateDataset(dsg);
        DatasetGraph tdb2 = asTdb2(dsg);

        // When
        final DatasetGraph viewU1 = createFilteredUnionView(tdb2, filterForUser(dsg, "u1"));
        final DatasetGraph viewU2 = createFilteredUnionView(tdb2, filterForUser(dsg, "u2"));
        final DatasetGraph viewU3 = createFilteredUnionView(tdb2, filterForUser(dsg, "u3"));

        // Then: u1 (employee) sees both graphs, u2 (contractor) only graph 2, u3 (no attributes) none
        assertEquals(Set.of(NG1.getURI(), NG2.getURI()), graphNames(viewU1, GRAPH_NAMES_QUERY));
        assertEquals(Set.of(NG2.getURI()), graphNames(viewU2, GRAPH_NAMES_QUERY));
        assertEquals(Set.of(), graphNames(viewU3, GRAPH_NAMES_QUERY));
    }

    @Test
    void givenAbacFilteringOverInMemoryDataset_whenListingGraphNames_thenOnlyVisibleGraphsReturned() {
        // Given: the general executor doesn't implement OpDatasetNames either, so this failed in memory too
        LabelsStore labels = createLabelsStore();
        final DatasetGraphLabelled dsg = buildABACDataset(labels, "!");
        populateDataset(dsg);

        // When
        final DatasetGraph viewU2 = createFilteredUnionView(dsg, filterForUser(dsg, "u2"));

        // Then
        assertEquals(Set.of(NG2.getURI()), graphNames(viewU2, GRAPH_NAMES_QUERY));
    }

    @Test
    void givenAbacFilteringOverTdb2_whenAskingForAGraphByName_thenOnlyVisibleGraphsFound() {
        // Given
        LabelsStore labels = createLabelsStore();
        final DatasetGraphLabelled dsg = buildABACDataset(labels, "!");
        populateDataset(dsg);
        DatasetGraph tdb2 = asTdb2(dsg);

        // When
        final DatasetGraph viewU2 = createFilteredUnionView(tdb2, filterForUser(dsg, "u2"));

        // Then
        assertFalse(askGraph(viewU2, NG1));
        assertTrue(askGraph(viewU2, NG2));
    }

    public static final class CustomQueryEngineFactory implements QueryEngineFactory {

        @Override
        public boolean accept(Query query, DatasetGraph dataset, Context context) {
            return dataset instanceof DatasetGraphChanges;
        }

        @Override
        public Plan create(Query query, DatasetGraph dataset, Binding inputBinding, Context context) {
            return new UnionGraphQueryEngine(query, dataset, inputBinding, context).getPlan();
        }

        @Override
        public boolean accept(Op op, DatasetGraph dataset, Context context) {
            return dataset instanceof DatasetGraphChanges;
        }

        @Override
        public Plan create(Op op, DatasetGraph dataset, Binding inputBinding, Context context) {
            return new UnionGraphQueryEngine(op, dataset, inputBinding, context).getPlan();
        }
    }

}
