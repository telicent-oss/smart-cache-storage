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
package io.telicent.smart.cache.storage.rdf;

import org.apache.commons.collections4.IteratorUtils;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphFilteredView;
import org.apache.jena.sparql.core.GraphView;
import org.apache.jena.sparql.core.Quad;
import org.apache.jena.sparql.graph.GraphReadOnly;
import org.apache.jena.util.iterator.WrappedIterator;

import java.util.*;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * An extension to the {@link DatasetGraphFilteredView} wrapper provided by Jena that ensures various methods properly
 * honour the union graph (see {@link Quad#isUnionGraph(Node)}) and the configured visible graphs on all code paths.
 * <p>
 * The base class {@link DatasetGraphFilteredView} <strong>DOES NOT</strong> guarantee to handle either of these things
 * consistently.  This means that depending on the code path that queries the view data can be accessed from graphs that
 * aren't supposed to be visible, the union graph may/may not work and wildcards ({@link Node#ANY}) can result in many
 * more graphs being queried than actually should be visible.  This implementation ensures all the relevant code paths
 * do the following:
 * </p>
 * <ul>
 *     <li>Uses {@link #getUnionGraph()} if the search pattern explicitly refers to the union graph.</li>
 *     <li>Uses {@link #getDefaultGraph()} if the search pattern explicitly refers to the default graph.</li>
 *     <li>If the graph field of a search pattern is a wildcard then converts that into a series of specific queries
 *     i.e. one for each visible graph.</li>
 *     <li>If the graph field refers to a graph that is not in the configured visible graphs immediately returns
 *     {@code false} or empty as appropriate short-circuiting any actual evaluation.</li>
 * </ul>
 */
public class DatasetGraphFilteredUnionView extends DatasetGraphFilteredView {

    private final Set<Node> visible;

    /**
     * Creates a new filtered view
     *
     * @param dsg           Base dataset to filter
     * @param filter        Quad filter (optional)
     * @param visibleGraphs Visible graphs for named graph access, union graph etc.
     */
    public DatasetGraphFilteredUnionView(DatasetGraph dsg, Predicate<Quad> filter, Collection<Node> visibleGraphs) {
        super(dsg, filter, visibleGraphs);
        this.visible = new HashSet<>(visibleGraphs);
    }

    /**
     * Gets the set of graphs considered visible
     *
     * @return Visible graphs
     */
    public Set<Node> getVisibleGraphs() {
        return Collections.unmodifiableSet(this.visible);
    }

    @Override
    public Iterator<Quad> find(Node g, Node s, Node p, Node o) {
        if (Quad.isUnionGraph(g)) {
            return getUnionGraph().find(s, p, o).mapWith(asUnionGraphQuad());
        } else if (Quad.isDefaultGraph(g)) {
            // Default graph always visible
            return super.find(g, s, p, o);
        } else if (isWildcard(g)) {
            // Find on the default graph and each visible graph
            return WrappedIterator.ofStream(Stream.concat(super.stream(Quad.defaultGraphIRI, s, p, o),
                                                          this.visible.stream()
                                                                      .flatMap(graph -> super.stream(graph, s, p, o))));
        } else if (!visible.contains(g)) {
            // Not a visible graph short-circuit doing any work and just return empty
            return IteratorUtils.emptyIterator();
        }
        // If we reach here we have a specific visible named graph to query, defer to parent implementation
        return super.find(g, s, p, o);
    }

    private boolean isWildcard(Node g) {
        return g == null || Objects.equals(g, Node.ANY);
    }

    private static Function<Triple, Quad> asUnionGraphQuad() {
        return t -> Quad.create(Quad.unionGraph, t);
    }

    /**
     * Safely converts a possibly {@code null} quad into a possibly {@code null} triple
     *
     * @param quad Quad
     * @return Triple
     */
    private static Triple asTriple(Quad quad) {
        return quad != null ? quad.asTriple() : null;
    }

    @Override
    public Iterator<Quad> find(Quad quad) {
        Node g = quad != null ? quad.getGraph() : null;
        if (Quad.isUnionGraph(g)) {
            return getUnionGraph().find(asTriple(quad)).mapWith(asUnionGraphQuad());
        } else if (Quad.isDefaultGraph(g)) {
            // Default graph always visible
            return super.find(quad);
        } else if (isWildcard(g)) {
            // Find on the default graph and each visible graph
            Node s = quad != null ? quad.getSubject() : Node.ANY;
            Node p = quad != null ? quad.getPredicate() : Node.ANY;
            Node o = quad != null ? quad.getObject() : Node.ANY;
            return WrappedIterator.ofStream(Stream.concat(super.stream(Quad.defaultGraphIRI, s, p, o),
                                                          this.visible.stream()
                                                                      .flatMap(graph -> super.stream(graph, s, p, o))));
        } else if (!visible.contains(g)) {
            // Not a visible graph so short-circuit doing any work and just return empty
            return IteratorUtils.emptyIterator();
        }
        // If we reach here we have a specific visible named graph to query, defer to parent implementation
        return super.find(quad);
    }

    @Override
    public boolean contains(Node g, Node s, Node p, Node o) {
        if (Quad.isUnionGraph(g)) {
            return getUnionGraph().contains(s, p, o);
        } else if (Quad.isDefaultGraph(g)) {
            // Default graph always visible
            return super.contains(g, s, p, o);
        } else if (isWildcard(g)) {
            // contains() is true if the default graph, or any visible graph, contains() a relevant quad
            return super.contains(Quad.defaultGraphIRI, s, p, o) || this.visible.stream()
                                                                                .anyMatch(graph -> super.contains(graph,
                                                                                                                  s, p,
                                                                                                                  o));
        } else if (!visible.contains(g)) {
            // If not a visible graph contains() is always false
            return false;
        }
        // If we reach here we have a specific visible named graph to query, defer to parent implementation
        return super.contains(g, s, p, o);
    }

    @Override
    public boolean contains(Quad quad) {
        Node g = quad != null ? quad.getGraph() : null;
        if (Quad.isUnionGraph(g)) {
            return getUnionGraph().contains(asTriple(quad));
        } else if (Quad.isDefaultGraph(g)) {
            // Default graph always visible
            return super.contains(quad);
        } else if (isWildcard(g)) {
            // contains() is true if the default graph, or any visible graph, contains() a relevant quad
            Node s = quad != null ? quad.getSubject() : Node.ANY;
            Node p = quad != null ? quad.getPredicate() : Node.ANY;
            Node o = quad != null ? quad.getObject() : Node.ANY;
            return super.contains(Quad.defaultGraphIRI, s, p, o) || this.visible.stream()
                                                                                .anyMatch(graph -> super.contains(graph,
                                                                                                                  s, p,
                                                                                                                  o));
        } else if (!visible.contains(g)) {
            // If not a visible graph contains() is always false
            return false;
        }
        // If we reach here we have a specific visible named graph to query, defer to parent implementation
        return super.contains(quad);
    }

    @Override
    public Iterator<Quad> findNG(Node g, Node s, Node p, Node o) {
        if (Quad.isUnionGraph(g)) {
            return getUnionGraph().find(s, p, o).mapWith(asUnionGraphQuad());
        } else if (Quad.isDefaultGraph(g)) {
            // Default graph always visible
            // Even though this is the findNG() method standard Jena behaviour does find stuff in the default graph
            // when it is explicitly named
            return super.findNG(g, s, p, o);
        } else if (isWildcard(g)) {
            // find only quads in visible graphs
            // NB - compared to other find()/stream() methods findNG() should not return anything from the default graph
            //      so it is intentionally omitted here and this aligns with standard Jena behaviour
            return WrappedIterator.ofStream(this.visible.stream().flatMap(graph -> super.stream(graph, s, p, o)));
        } else if (!this.visible.contains(g)) {
            // If not a visible graph short-circuit doing any work and return empty
            return IteratorUtils.emptyIterator();
        }
        // If we reach here we have a specific visible named graph to query, defer to parent implementation
        return super.findNG(g, s, p, o);
    }

    @Override
    public Stream<Quad> stream(Node g, Node s, Node p, Node o) {
        if (Quad.isUnionGraph(g)) {
            return getUnionGraph().stream(s, p, o).map(asUnionGraphQuad());
        } else if (Quad.isDefaultGraph(g)) {
            // Default graph always visible
            return super.stream(g, s, p, o);
        } else if (isWildcard(g)) {
            // stream only quads in default and visible graphs
            return Stream.concat(super.stream(Quad.defaultGraphIRI, s, p, o),
                                 this.visible.stream().flatMap(graph -> super.stream(graph, s, p, o)));
        } else if (!this.visible.contains(g)) {
            // If not a visible graph short-circuit doing any work and return empty
            return Stream.empty();
        }
        return super.stream(g, s, p, o);
    }

    @Override
    public Iterator<Quad> find() {
        // Redirect the find everything call through our overload which handles ensuring only visible graphs are queried
        return this.find(Node.ANY, Node.ANY, Node.ANY, Node.ANY);
    }

    @Override
    public Stream<Quad> stream() {
        // Redirect the stream everything call through our overload which handles ensuring only visible graphs are
        // queried
        return this.stream(Node.ANY, Node.ANY, Node.ANY, Node.ANY);
    }

    @Override
    public Graph getGraph(Node graphNode) {
        if (Quad.isUnionGraph(graphNode)) {
            return getUnionGraph();
        } else if (Quad.isDefaultGraph(graphNode)) {
            return getDefaultGraph();
        } else if (isWildcard(graphNode) || !this.visible.contains(graphNode)) {
            // Getting a graph by wildcard, or referencing a graph that is not visible, results in null
            return null;
        }

        // Otherwise provide a GraphView onto this view, that will ensure any calls come through this view and apply the
        // filtering
        Graph g = GraphView.createNamedGraph(this, graphNode);
        return new GraphReadOnly(g);
    }
}
