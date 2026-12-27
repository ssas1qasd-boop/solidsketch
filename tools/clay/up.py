import pickle,numpy as np
class U(pickle.Unpickler):
    def find_class(s,m,n):
        if m.split('.')[0] in('numpy','builtins','collections'): return super().find_class(m,n)
        raise Exception((m,n))
def load(f): return U(open(f,'rb')).load()
