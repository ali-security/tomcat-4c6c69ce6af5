/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.tomcat.websocket;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

import javax.naming.NamingException;

import org.junit.Assert;

import org.apache.tomcat.InstanceManager;

/**
 * An {@link InstanceManager} that tracks the instances it has created or registered so tests can check that every
 * instance is passed back to {@link #destroyInstance(Object)}. Instance managers that perform clean-up when an instance
 * is destroyed (e.g. CDI integrations) retain each registered instance until then, so any instance that is never
 * destroyed is leaked.
 */
public class TesterInstanceManager implements InstanceManager {

    private final Map<Object,Object> live = Collections.synchronizedMap(new IdentityHashMap<>());
    private final List<Object> created = Collections.synchronizedList(new ArrayList<>());
    private final List<Object> destroyed = Collections.synchronizedList(new ArrayList<>());
    private final List<Object> destroyedUnknown = Collections.synchronizedList(new ArrayList<>());
    private final Set<Class<?>> failOn = new CopyOnWriteArraySet<>();
    private final Set<Class<?>> failRegistrationOf = new CopyOnWriteArraySet<>();


    /**
     * Installs this instance manager on the given container so it is used for all sessions the container creates.
     *
     * @param container The container
     */
    public void install(WsWebSocketContainer container) {
        container.setInstanceManager(this);
    }


    /**
     * Configure this instance manager to throw an {@link IllegalStateException} when asked to create an instance of
     * the given class.
     *
     * @param clazz The class for which instance creation should fail
     */
    public void failOn(Class<?> clazz) {
        failOn.add(clazz);
    }


    /**
     * Configure this instance manager to throw a {@link NamingException} when asked to register an instance of the
     * given class.
     *
     * @param clazz The class for which instance registration should fail
     */
    public void failRegistrationOf(Class<?> clazz) {
        failRegistrationOf.add(clazz);
    }


    @Override
    public Object newInstance(Class<?> clazz) throws IllegalAccessException, InvocationTargetException,
            NamingException, InstantiationException, IllegalArgumentException, NoSuchMethodException, SecurityException {
        if (failOn.contains(clazz)) {
            throw new IllegalStateException("Instance creation failed for [" + clazz.getName() + "]");
        }
        Object o = clazz.getConstructor().newInstance();
        register(o);
        return o;
    }


    @Override
    public Object newInstance(String className) throws IllegalAccessException, InvocationTargetException,
            NamingException, InstantiationException, ClassNotFoundException, IllegalArgumentException,
            NoSuchMethodException, SecurityException {
        return newInstance(className, Thread.currentThread().getContextClassLoader());
    }


    @Override
    public Object newInstance(String fqcn, ClassLoader classLoader) throws IllegalAccessException,
            InvocationTargetException, NamingException, InstantiationException, ClassNotFoundException,
            IllegalArgumentException, NoSuchMethodException, SecurityException {
        return newInstance(Class.forName(fqcn, true, classLoader));
    }


    @Override
    public void newInstance(Object o) throws IllegalAccessException, InvocationTargetException, NamingException {
        if (failRegistrationOf.contains(o.getClass())) {
            throw new NamingException("Instance registration failed for [" + o.getClass().getName() + "]");
        }
        register(o);
    }


    @Override
    public void destroyInstance(Object o) throws IllegalAccessException, InvocationTargetException {
        if (live.remove(o) == null) {
            destroyedUnknown.add(o);
        } else {
            destroyed.add(o);
        }
    }


    private void register(Object o) {
        created.add(o);
        live.put(o, o);
    }


    /**
     * Returns the number of instances of the given type that have been created or registered.
     *
     * @param type The type of instance to count
     *
     * @return the number of created instances of the given type
     */
    public int getCreatedCount(Class<?> type) {
        int count = 0;
        synchronized (created) {
            for (Object o : created) {
                if (type.isInstance(o)) {
                    count++;
                }
            }
        }
        return count;
    }


    /**
     * Returns the number of registered instances of the given type that have not been destroyed.
     *
     * @param type The type of instance to count
     *
     * @return the number of live instances of the given type
     */
    public int getLiveCount(Class<?> type) {
        int count = 0;
        synchronized (live) {
            for (Object o : live.keySet()) {
                if (type.isInstance(o)) {
                    count++;
                }
            }
        }
        return count;
    }


    /**
     * Returns the number of registered instances of the given type that have been destroyed.
     *
     * @param type The type of instance to count
     *
     * @return the number of destroyed instances of the given type
     */
    public int getDestroyedCount(Class<?> type) {
        int count = 0;
        synchronized (destroyed) {
            for (Object o : destroyed) {
                if (type.isInstance(o)) {
                    count++;
                }
            }
        }
        return count;
    }


    /**
     * Waits for at least one instance of the given type to be created and then for all registered instances of the
     * given type to be destroyed.
     *
     * @param type The type of instance to wait for
     *
     * @return the number of live instances of the given type once the wait completes or times out
     *
     * @throws InterruptedException if interrupted while waiting
     */
    public int awaitNoLiveInstances(Class<?> type) throws InterruptedException {
        int count = 0;
        // 10s should be plenty
        while ((getCreatedCount(type) == 0 || getLiveCount(type) > 0) && count < 200) {
            Thread.sleep(50);
            count++;
        }
        return getLiveCount(type);
    }


    /**
     * Checks that every instance passed to {@link #destroyInstance(Object)} was an instance this instance manager had
     * created or registered and had not already destroyed.
     */
    public void assertNoUnknownDestroyed() {
        synchronized (destroyedUnknown) {
            Assert.assertTrue("Instances destroyed that were not registered: " + destroyedUnknown,
                    destroyedUnknown.isEmpty());
        }
    }
}
